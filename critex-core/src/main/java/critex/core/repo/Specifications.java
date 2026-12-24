package critex.core.repo;

import critex.core.model.*;
import jakarta.persistence.criteria.*;
import org.springframework.data.jpa.domain.Specification;

import java.util.*;

/**
 * Turns a {@link ReportCondition} into a Spring Data JPA {@link Specification}.
 *
 * <ul>
 *   <li>The main filter and each join's filter give {@code (and-parameters) AND (or-group) ...};
 *       all of them are joined with AND. An OR group inside an OR group is rejected.</li>
 *   <li>A parameter with a null value is skipped, except for the operators that take no value
 *       (NULL, NOT_NULL, IS_EMPTY, IS_NOT_EMPTY).</li>
 *   <li>A key may be a dotted path; its first segment reuses a join or fetch of that name when the
 *       condition has one.</li>
 *   <li>Fetch joins are applied only when the query selects the entity itself; count, exists and
 *       projection queries get plain joins instead.</li>
 *   <li>An operator that gives no predicate, a BETWEEN with one null bound, an IN without a collection
 *       a nested OR group and a fetch under a plain join fail with {@link IllegalArgumentException}; all but the first
 *       already when {@link #of} is called.</li>
 * </ul>
 */
public final class Specifications {

    /** Escape character used for every LIKE-based operator. */
    static final char LIKE_ESCAPE = '\\';

    private static final Set<Operator> NO_VALUE =
            EnumSet.of(Operator.NULL, Operator.NOT_NULL, Operator.IS_EMPTY, Operator.IS_NOT_EMPTY);

    private Specifications() {
    }

    /** The specification of {@code condition}. The condition is read when the query is built. */
    public static <T> Specification<T> of(ReportCondition condition) {
        return of(condition, false);
    }

    /**
     * As {@link #of(ReportCondition)}; with {@code limited}, a fetch of a collection fails when the query
     * is built, because the read is paged or limited. The condition is checked here first, so that a
     * malformed condition fails with {@link IllegalArgumentException} before any repository call.
     */
    static <T> Specification<T> of(ReportCondition condition, boolean limited) {
        if (condition == null) {
            throw new IllegalArgumentException("Condition is null");
        }
        validate(condition);
        return (root, query, cb) -> toPredicate(condition, limited, root, query, cb);
    }

    /** Checks join nesting and parameter shapes, so that errors show before the query runs. */
    private static void validate(ReportCondition condition) {
        validate(condition.getFilter());
        validateJoins(condition.getJoins(), true);
    }

    private static void validateJoins(Collection<JoinReport> joins, boolean parentIsFetch) {
        for (JoinReport join : joins) {
            checkFetchParent(join, parentIsFetch);
            validate(join.getFilter());
            validateJoins(join.getInnerJoin(), join.isFetch());
        }
    }

    private static void validate(ReportFilter filter) {
        for (ConditionParameter parameter : filter.getParameters()) {
            if (parameter.getValue() == null) {
                continue;
            }
            switch (parameter.getOperator()) {
                case BETWEEN, NOT_BETWEEN -> isEmptyBetween(parameter);
                case IN, NOT_IN -> collection(parameter);
                default -> {
                }
            }
        }
        for (ReportFilter group : filter.getOrFilters()) {
            if (!group.getOrFilters().isEmpty()) {
                throw new IllegalArgumentException("An OR filter cannot have an OR filter of its own: add each group"
                        + " to the main filter with addOrFilter");
            }
            validate(group);
        }
    }

    private static void checkFetchParent(JoinReport join, boolean parentIsFetch) {
        if (join.isFetch() && !parentIsFetch) {
            throw new IllegalArgumentException("Join '" + join.getKey()
                    + "' is a fetch under a plain join: a fetch can only follow the root or another fetch");
        }
    }

    /**
     * {@code id = :id}, for an entity whose id attribute is named {@code id}. For use with
     * {@link LockingSpecificationExecutor#findOne}; {@link SpecQuery#findById} finds the id attribute itself.
     *
     * @throws IllegalArgumentException if {@code id} is null
     */
    public static <T> Specification<T> byId(Object id) {
        return of(new ReportCondition().addRequiredEqual("id", id));
    }

    /**
     * {@code id in (:ids)}, for an entity whose id attribute is named {@code id}.
     *
     * @throws IllegalArgumentException if {@code ids} is null or empty
     */
    public static <T> Specification<T> byIds(Collection<?> ids) {
        return of(new ReportCondition().addRequiredIn("id", ids));
    }

    private static Predicate toPredicate(ReportCondition condition, boolean limited, Root<?> root,
                                         CriteriaQuery<?> query, CriteriaBuilder cb) {
        boolean selectsEntity = query != null && query.getResultType().isAssignableFrom(root.getJavaType());
        if (query != null && condition.isDistinct()) {
            query.distinct(true);
        }
        List<Predicate> predicates = new ArrayList<>();
        // joins first, so that dotted keys of the main filter can reuse them
        addJoins(root, condition.getJoins(), true, selectsEntity, limited, cb, predicates);
        addFilter(root, condition.getFilter(), cb, predicates);
        return predicates.isEmpty() ? cb.conjunction() : cb.and(predicates.toArray(Predicate[]::new));
    }

    private static void addJoins(From<?, ?> parent, Collection<JoinReport> joins, boolean parentIsFetch,
                                 boolean selectsEntity, boolean limited, CriteriaBuilder cb, List<Predicate> out) {
        for (JoinReport join : joins) {
            checkFetchParent(join, parentIsFetch);
            From<?, ?> from;
            if (selectsEntity && join.isFetch()) {
                Fetch<?, ?> fetch = parent.fetch(join.getKey(), join.getJoinType());
                if (limited && fetch.getAttribute().isCollection()) {
                    throw new IllegalArgumentException("Join '" + join.getKey() + "' fetches a collection in a paged or"
                            + " limited read: use a plain join, or read by id (findById / findAllByIds)");
                }
                from = (From<?, ?>) fetch;
            } else {
                from = parent.join(join.getKey(), join.getJoinType());
            }
            addFilter(from, join.getFilter(), cb, out);
            addJoins(from, join.getInnerJoin(), join.isFetch(), selectsEntity, limited, cb, out);
        }
    }

    private static void addFilter(From<?, ?> from, ReportFilter filter, CriteriaBuilder cb, List<Predicate> out) {
        Predicate and = combine(from, filter.getParameters(), cb, true);
        if (and != null) {
            out.add(and);
        }
        for (ReportFilter group : filter.getOrFilters()) {
            Predicate or = combine(from, group.getParameters(), cb, false);
            if (or != null) {
                out.add(or);
            }
        }
    }

    private static Predicate combine(From<?, ?> from, List<ConditionParameter> parameters, CriteriaBuilder cb,
                                     boolean and) {
        List<Predicate> predicates = new ArrayList<>();
        for (ConditionParameter parameter : parameters) {
            if (parameter.getValue() == null && !NO_VALUE.contains(parameter.getOperator())) {
                continue;
            }
            if (isEmptyBetween(parameter)) {
                continue;
            }
            predicates.add(predicate(cb, parameter, path(from, parameter.getKey())));
        }
        if (predicates.isEmpty()) {
            return null;
        }
        Predicate[] array = predicates.toArray(Predicate[]::new);
        return and ? cb.and(array) : cb.or(array);
    }

    private static boolean isEmptyBetween(ConditionParameter parameter) {
        if (parameter.getOperator() != Operator.BETWEEN && parameter.getOperator() != Operator.NOT_BETWEEN) {
            return false;
        }
        Object[] bounds = bounds(parameter);
        if (bounds[0] == null && bounds[1] == null) {
            return true;
        }
        if (bounds[0] == null || bounds[1] == null) {
            throw new IllegalArgumentException(parameter.getOperator() + " on '" + parameter.getKey()
                    + "' has one null bound: use a min or max condition for an open range");
        }
        return false;
    }

    private static Object[] bounds(ConditionParameter parameter) {
        if (!(parameter.getValue() instanceof Object[] bounds) || bounds.length != 2) {
            throw new IllegalArgumentException(parameter.getOperator() + " on '" + parameter.getKey()
                    + "' needs an array of two bounds");
        }
        return bounds;
    }

    private static Path<?> path(From<?, ?> from, String key) {
        String[] segments = key.split("\\.");
        Path<?> path = null;
        if (segments.length > 1) {
            path = existingJoin(from, segments[0]);
        }
        if (path == null) {
            path = from.get(segments[0]);
        }
        for (int i = 1; i < segments.length; i++) {
            path = path.get(segments[i]);
        }
        return path;
    }

    private static Path<?> existingJoin(From<?, ?> from, String name) {
        for (var join : from.getJoins()) {
            if (join.getAttribute().getName().equals(name)) {
                return join;
            }
        }
        for (Fetch<?, ?> fetch : from.getFetches()) {
            if (fetch.getAttribute().getName().equals(name) && fetch instanceof Path<?> path) {
                return path;
            }
        }
        return null;
    }

    /** Escapes the LIKE wildcards ({@code %}, {@code _}) and the escape character in user input. */
    private static String escapeLike(Object value) {
        return value.toString()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static String lowerEscaped(Object value) {
        return escapeLike(value.toString().toLowerCase(Locale.ROOT));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static Predicate predicate(CriteriaBuilder cb, ConditionParameter parameter, Path path) {
        Operator operator = parameter.getOperator();
        Object value = parameter.getValue();
        Expression<String> text = path;
        Predicate predicate = switch (operator) {
            case LIKE, CONTAINS -> cb.like(text, "%" + escapeLike(value) + "%", LIKE_ESCAPE);
            case LIKE_IGNORE_CASE, CONTAINS_IGNORE_CASE ->
                    cb.like(cb.lower(text), "%" + lowerEscaped(value) + "%", LIKE_ESCAPE);
            case NOT_CONTAINS -> cb.notLike(text, "%" + escapeLike(value) + "%", LIKE_ESCAPE);
            case NOT_CONTAINS_IGNORE_CASE -> cb.notLike(cb.lower(text), "%" + lowerEscaped(value) + "%", LIKE_ESCAPE);
            case STARTS_WITH -> cb.like(text, escapeLike(value) + "%", LIKE_ESCAPE);
            case ENDS_WITH -> cb.like(text, "%" + escapeLike(value), LIKE_ESCAPE);
            case STARTS_WITH_IGNORE_CASE -> cb.like(cb.lower(text), lowerEscaped(value) + "%", LIKE_ESCAPE);
            case ENDS_WITH_IGNORE_CASE -> cb.like(cb.lower(text), "%" + lowerEscaped(value), LIKE_ESCAPE);
            case EQUALS -> cb.equal(path, value);
            case EQUALS_IGNORE_CASE -> cb.equal(cb.lower(text), value.toString().toLowerCase(Locale.ROOT));
            case NOT_EQUALS -> cb.notEqual(path, value);
            case LESS_EQUALS -> cb.le(path, (Number) value);
            case GREATER_EQUALS -> cb.ge(path, (Number) value);
            case LESS_EQUALS_TIME -> cb.lessThanOrEqualTo(path, (Comparable) value);
            case GREATER_EQUALS_TIME -> cb.greaterThanOrEqualTo(path, (Comparable) value);
            case GREATER_THAN -> cb.gt(path, (Number) value);
            case GREATER_THAN_TIME -> cb.greaterThan(path, (Comparable) value);
            case LESS_THAN -> cb.lt(path, (Number) value);
            case LESS_THAN_TIME -> cb.lessThan(path, (Comparable) value);
            case IN -> path.in(collection(parameter));
            case NOT_IN -> cb.not(path.in(collection(parameter)));
            case NULL -> cb.isNull(path);
            case NOT_NULL -> cb.isNotNull(path);
            case BETWEEN -> {
                Object[] bounds = bounds(parameter);
                yield cb.between(path, (Comparable) bounds[0], (Comparable) bounds[1]);
            }
            case NOT_BETWEEN -> {
                Object[] bounds = bounds(parameter);
                yield cb.not(cb.between(path, (Comparable) bounds[0], (Comparable) bounds[1]));
            }
            case IS_EMPTY -> cb.isEmpty(path);
            case IS_NOT_EMPTY -> cb.isNotEmpty(path);
            case SIZE_EQUALS -> cb.equal(cb.size(path), (Integer) value);
            case SIZE_GREATER_THAN -> cb.gt(cb.size(path), (Integer) value);
            case SIZE_LESS_THAN -> cb.lt(cb.size(path), (Integer) value);
            case SIZE_GREATER_EQUALS -> cb.ge(cb.size(path), (Integer) value);
            case SIZE_LESS_EQUALS -> cb.le(cb.size(path), (Integer) value);
        };
        if (predicate == null) {
            throw new IllegalArgumentException("Operator " + operator + " on '" + parameter.getKey()
                    + "' produced no predicate");
        }
        return predicate;
    }

    private static Collection<?> collection(ConditionParameter parameter) {
        if (!(parameter.getValue() instanceof Collection<?> values)) {
            throw new IllegalArgumentException(parameter.getOperator() + " on '" + parameter.getKey()
                    + "' needs a collection");
        }
        return values;
    }
}
