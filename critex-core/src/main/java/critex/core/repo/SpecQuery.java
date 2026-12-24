package critex.core.repo;

import critex.core.model.*;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Id;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.beans.Introspector;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Read-only queries on one entity, built from {@link ReportCondition}s. Holds a Spring Data
 * {@link JpaSpecificationExecutor}; it never writes.
 *
 * <h2>Use</h2>
 * Keep one as a field, or extend {@link AbstractService}, which holds one for you.
 * <pre>{@code
 * interface PostRepository extends JpaRepository<Post, Long>, JpaSpecificationExecutor<Post> {}
 *
 * @Service
 * class PostSearch {
 *     private final SpecQuery<Post> query;
 *
 *     PostSearch(PostRepository repository) {
 *         this.query = SpecQuery.of(repository, Post.class, Set.of("title", "createdAt"));
 *     }
 *
 *     List<Post> visible(long tenantId, String title, int page) {
 *         ReportCondition condition = new ReportCondition()
 *                 .addRequiredEqual("tenantId", tenantId)      // never dropped
 *                 .addLikeIgnoreCase("title", title)           // dropped when title is null
 *                 .addNull("deletedAt");
 *         return query.findAll(condition, PageRequestParam.of(page, 20, "title"));
 *     }
 * }
 * }</pre>
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li><strong>Null values.</strong> The optional {@code add*} methods drop a condition whose value is
 *       null. A condition that must always apply (tenant or owner scoping) uses {@code addRequiredEqual}
 *       / {@code addRequiredIn}, which throw on a null or empty value.</li>
 *   <li><strong>Partitioned tables.</strong> For an entity marked {@link Partitioned}, every read
 *       (including {@link #count}, {@link #exists}, {@link #findById}, {@link #findAllByIds},
 *       {@link #scroll} and the projections) fails with {@link IllegalArgumentException} unless the main
 *       AND filter of the condition bounds the partition attribute from below (BETWEEN, or a
 *       greater-than / greater-equals operator) and from above (BETWEEN, or a less-than / less-equals
 *       operator), both with non-null values. {@code findById} and {@code findAllByIds} take
 *       the range as arguments ({@code from} inclusive, {@code to} exclusive). The guard looks at the
 *       queried entity only, not at joined entities.</li>
 *   <li><strong>Fetch is opt-in.</strong> Joins come only from the condition or from the
 *       {@link JoinReport} arguments: {@link JoinReport#of} is a plain join, {@link JoinReport#fetch} a
 *       fetch join. No method takes a list of strings. A paged or limited read ({@link #findAll(ReportCondition, PageRequestParam)},
 *       {@link #findPage}, {@link #scroll}, {@link #findOne}, {@link #search}) must not fetch a
 *       collection: it fails with {@code InvalidDataAccessApiUsageException} (cause
 *       {@link IllegalArgumentException}) when the query is built. A to-one fetch is fine there.
 *       {@link #findById} and {@link #findAllByIds} have no limit and may fetch collections. Count,
 *       exists and projections turn fetches into plain joins. A filter on a fetched collection loads only
 *       the matching children. Applications should also set
 *       {@code spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch=true},
 *       so that no other query pages a collection fetch in memory.</li>
 *   <li><strong>Sorting.</strong> Only the sortable fields given to {@link #of(JpaSpecificationExecutor,
 *       Class, Set)} may be sorted on, by a {@link PageRequestParam} or by the {@link Sort} of
 *       {@link #scroll}; anything else fails with {@link IllegalArgumentException}. Page size and scroll
 *       limit are clamped to {@link PaginationUtils#MAX_PAGE_SIZE}.</li>
 *   <li><strong>Read side only.</strong> Writes go through the Spring Data repository itself.</li>
 * </ul>
 *
 * @param <T> the entity type
 */
public final class SpecQuery<T> {

    private static final Set<Operator> LOWER_BOUNDS = EnumSet.of(
            Operator.GREATER_EQUALS_TIME, Operator.GREATER_THAN_TIME, Operator.GREATER_EQUALS, Operator.GREATER_THAN);
    private static final Set<Operator> UPPER_BOUNDS = EnumSet.of(
            Operator.LESS_EQUALS_TIME, Operator.LESS_THAN_TIME, Operator.LESS_EQUALS, Operator.LESS_THAN);

    private final JpaSpecificationExecutor<T> repository;
    private final Class<T> type;
    private final Set<String> sortableFields;
    private final String partitionAttribute;
    private final String idAttribute;

    private SpecQuery(JpaSpecificationExecutor<T> repository, Class<T> type, Set<String> sortableFields) {
        if (repository == null || type == null) {
            throw new IllegalArgumentException("SpecQuery needs a repository and an entity class");
        }
        this.repository = repository;
        this.type = type;
        this.sortableFields = sortableFields == null ? Set.of() : Set.copyOf(sortableFields);
        Partitioned partitioned = type.getAnnotation(Partitioned.class);
        this.partitionAttribute = partitioned == null ? null : partitioned.by();
        if (partitionAttribute != null && findField(type, partitionAttribute) == null) {
            throw new IllegalArgumentException(type.getSimpleName() + " is @Partitioned by '" + partitionAttribute
                    + "', which is not an attribute of it");
        }
        this.idAttribute = idAttribute(type, partitionAttribute);
    }

    /** Queries on {@code type}; no sorting allowed. */
    public static <T> SpecQuery<T> of(JpaSpecificationExecutor<T> repository, Class<T> type) {
        return new SpecQuery<>(repository, type, Set.of());
    }

    /** Queries on {@code type}; sorting allowed on {@code sortableFields} only. */
    public static <T> SpecQuery<T> of(JpaSpecificationExecutor<T> repository, Class<T> type, Set<String> sortableFields) {
        return new SpecQuery<>(repository, type, sortableFields);
    }

    // ---- lists and pages ----

    /** One page of rows, without a count query. */
    public List<T> findAll(ReportCondition condition, PageRequestParam pageRequest) {
        Pageable pageable = pageable(pageRequest);
        return repository.findBy(limitedSpec(condition), q -> q.slice(pageable)).getContent();
    }

    /** One page of rows, with the total (one extra count query). */
    public Page<T> findPage(ReportCondition condition, PageRequestParam pageRequest) {
        Pageable pageable = pageable(pageRequest);
        return repository.findAll(limitedSpec(condition), pageable);
    }

    /**
     * Keyset paging: up to {@code limit} rows after {@code position}, in {@code sort} order (the id
     * is added to the sort by Spring Data to make it unique). Start with
     * {@code ScrollPosition.keyset()}, continue with {@code window.positionAt(window.size() - 1)}.
     */
    public Window<T> scroll(ReportCondition condition, Sort sort, int limit, ScrollPosition position) {
        if (position == null) {
            throw new IllegalArgumentException("Scroll position is null: start with ScrollPosition.keyset()");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("Scroll limit must be at least 1");
        }
        Sort order = sort == null ? Sort.unsorted() : sort;
        PaginationUtils.checkSort(order, sortableFields);
        int size = Math.min(limit, PaginationUtils.MAX_PAGE_SIZE);
        return repository.findBy(limitedSpec(condition), q -> q.sortBy(order).limit(size).scroll(position));
    }

    /**
     * Text search: rows matching {@code condition} where at least one of {@code fields} contains
     * {@code text} (case-insensitive, wildcards escaped). A null {@code text} matches every row of the
     * condition. {@code condition} is not changed.
     */
    public Page<T> search(ReportCondition condition, String text, Collection<String> fields, PageRequestParam pageRequest) {
        if (fields == null || fields.isEmpty()) {
            throw new IllegalArgumentException("Search needs at least one field");
        }
        ReportFilter or = new ReportFilter();
        fields.forEach(field -> or.addLikeIgnoreCase(field, text));
        Specification<T> spec = limitedSpec(condition).and(Specifications.of(new ReportCondition().setOrFilter(or)));
        return repository.findAll(spec, pageable(pageRequest));
    }

    /** All rows matching {@code condition}. Unbounded: use it only where the condition bounds the result. */
    public List<T> findAll(ReportCondition condition) {
        return repository.findAll(spec(condition));
    }

    // ---- single rows ----

    /**
     * The one row matching {@code condition}, if any. Reads at most two rows; with joins, two distinct
     * rows, so that a row repeated by a to-many join cannot hide a second match.
     *
     * @throws IncorrectResultSizeDataAccessException if more than one row matches
     */
    public Optional<T> findOne(ReportCondition condition) {
        Specification<T> spec = limitedSpec(condition);
        Specification<T> unique = condition.getJoins().isEmpty() ? spec : (root, query, cb) -> {
            query.distinct(true);
            return spec.toPredicate(root, query, cb);
        };
        return single(repository.findBy(unique, q -> q.limit(2).all()));
    }

    /**
     * The row with this id, with the given joins. For an entity that is not {@link Partitioned}.
     *
     * @throws IllegalArgumentException if {@code id} is null or the entity is partitioned
     */
    public Optional<T> findById(Object id, JoinReport... joins) {
        if (partitionAttribute != null) {
            throw new IllegalArgumentException(type.getSimpleName() + " is partitioned by '" + partitionAttribute
                    + "': use findById(id, from, to, joins)");
        }
        return findById(new ReportCondition(), id, joins);
    }

    /**
     * The row with this id whose partition attribute is in {@code [from, to)}. For a {@link Partitioned}
     * entity.
     *
     * @throws IllegalArgumentException if an argument is null or the entity is not partitioned
     */
    public <C extends Comparable<? super C>> Optional<T> findById(Object id, C from, C to, JoinReport... joins) {
        return findById(rangeCondition(from, to), id, joins);
    }

    /** The rows with these ids, with the given joins. For an entity that is not {@link Partitioned}. */
    public List<T> findAllByIds(Collection<?> ids, JoinReport... joins) {
        if (partitionAttribute != null) {
            throw new IllegalArgumentException(type.getSimpleName() + " is partitioned by '" + partitionAttribute
                    + "': use findAllByIds(ids, from, to, joins)");
        }
        return findAllByIds(new ReportCondition(), ids, joins);
    }

    /** The rows with these ids whose partition attribute is in {@code [from, to)}. For a {@link Partitioned} entity. */
    public <C extends Comparable<? super C>> List<T> findAllByIds(Collection<?> ids, C from, C to, JoinReport... joins) {
        return findAllByIds(rangeCondition(from, to), ids, joins);
    }

    // ---- locked single rows ----

    /**
     * The row with this id, read with a {@code PESSIMISTIC_WRITE} lock ({@code select ... for update})
     * through {@link LockingSpecificationExecutor#findOne}. For an entity that is not {@link Partitioned}.
     * Call it inside a transaction; the lock is held until the transaction ends.
     *
     * <p><strong>Low-contention rows only.</strong> See {@link LockingSpecificationExecutor}.
     *
     * @throws IllegalStateException    if the repository given to {@link #of} is not a
     *                                  {@link LockingSpecificationExecutor}
     * @throws IllegalArgumentException if {@code id} is null or the entity is partitioned
     */
    public Optional<T> lockById(Object id) {
        LockingSpecificationExecutor<T> locking = locking();
        if (partitionAttribute != null) {
            throw new IllegalArgumentException(type.getSimpleName() + " is partitioned by '" + partitionAttribute
                    + "': use lockById(id, from, to)");
        }
        return lockById(locking, new ReportCondition(), id);
    }

    /**
     * As {@link #lockById(Object)}, for a {@link Partitioned} entity: the row with this id whose partition
     * attribute is in {@code [from, to)}.
     *
     * @throws IllegalStateException    if the repository given to {@link #of} is not a
     *                                  {@link LockingSpecificationExecutor}
     * @throws IllegalArgumentException if an argument is null or the entity is not partitioned
     */
    public <C extends Comparable<? super C>> Optional<T> lockById(Object id, C from, C to) {
        LockingSpecificationExecutor<T> locking = locking();
        return lockById(locking, rangeCondition(from, to), id);
    }

    // ---- aggregates ----

    public long count(ReportCondition condition) {
        return repository.count(spec(condition));
    }

    public boolean exists(ReportCondition condition) {
        return repository.exists(spec(condition));
    }

    // ---- projections ----

    /**
     * All rows matching {@code condition}, as {@code projection} (an interface or a DTO class whose
     * properties match the entity's). Unbounded: use it only where the condition bounds the result.
     */
    public <D> List<D> findAllDto(ReportCondition condition, Class<D> projection) {
        requireProjection(projection);
        return repository.findBy(spec(condition), q -> q.as(projection).all());
    }

    /** One page of rows matching {@code condition}, as {@code projection}, with the total. */
    public <D> Page<D> findPageDto(ReportCondition condition, Class<D> projection, PageRequestParam pageRequest) {
        requireProjection(projection);
        Pageable pageable = pageable(pageRequest);
        return repository.findBy(limitedSpec(condition), q -> q.as(projection).page(pageable));
    }

    // ---- internals ----

    private Specification<T> spec(ReportCondition condition) {
        return spec(condition, false);
    }

    /** For a paged or limited read: a collection fetch fails instead of being paged. */
    private Specification<T> limitedSpec(ReportCondition condition) {
        return spec(condition, true);
    }

    private Specification<T> spec(ReportCondition condition, boolean limited) {
        if (condition == null) {
            throw new IllegalArgumentException("Condition is null");
        }
        checkPartitionRange(condition);
        return Specifications.of(condition, limited);
    }

    private Pageable pageable(PageRequestParam pageRequest) {
        return PaginationUtils.getPageRequest(pageRequest, sortableFields);
    }

    private void checkPartitionRange(ReportCondition condition) {
        if (partitionAttribute == null) {
            return;
        }
        boolean lower = false;
        boolean upper = false;
        for (ConditionParameter parameter : condition.getFilter().getParameters()) {
            if (!partitionAttribute.equals(parameter.getKey()) || parameter.getValue() == null) {
                continue;
            }
            Operator operator = parameter.getOperator();
            if (operator == Operator.BETWEEN) {
                if (parameter.getValue() instanceof Object[] bounds && bounds.length == 2
                        && bounds[0] != null && bounds[1] != null) {
                    lower = true;
                    upper = true;
                }
            } else if (LOWER_BOUNDS.contains(operator)) {
                lower = true;
            } else if (UPPER_BOUNDS.contains(operator)) {
                upper = true;
            }
        }
        if (!lower || !upper) {
            throw new IllegalArgumentException(type.getSimpleName() + " is partitioned by '" + partitionAttribute
                    + "': every query needs a lower and an upper bound on it");
        }
    }

    private <C extends Comparable<? super C>> ReportCondition rangeCondition(C from, C to) {
        if (partitionAttribute == null) {
            throw new IllegalArgumentException(type.getSimpleName() + " is not partitioned: call the method without a range");
        }
        if (from == null || to == null) {
            throw new IllegalArgumentException("The partition range of " + type.getSimpleName() + " needs both bounds");
        }
        return new ReportCondition()
                .addMinDate(partitionAttribute, from)
                .addLessThanDate(partitionAttribute, to);
    }

    private Optional<T> findById(ReportCondition condition, Object id, JoinReport[] joins) {
        if (id == null) {
            throw new IllegalArgumentException("Id is null");
        }
        condition.addRequiredEqual(requireIdAttribute(), id);
        addJoins(condition, joins);
        return single(repository.findAll(spec(condition)));
    }

    private LockingSpecificationExecutor<T> locking() {
        if (!(repository instanceof LockingSpecificationExecutor<T> locking)) {
            throw new IllegalStateException("lockById needs a repository that extends LockingSpecificationExecutor; the"
                    + " repository of " + type.getSimpleName() + " does not");
        }
        return locking;
    }

    private Optional<T> lockById(LockingSpecificationExecutor<T> locking, ReportCondition condition, Object id) {
        if (id == null) {
            throw new IllegalArgumentException("Id is null");
        }
        condition.addRequiredEqual(requireIdAttribute(), id);
        return locking.findOne(spec(condition));
    }

    private List<T> findAllByIds(ReportCondition condition, Collection<?> ids, JoinReport[] joins) {
        if (ids == null || ids.isEmpty()) {
            checkPartitionRange(condition);
            return List.of();
        }
        condition.addRequiredIn(requireIdAttribute(), ids);
        addJoins(condition, joins);
        return repository.findAll(spec(condition)).stream().distinct().toList();
    }

    private static void addJoins(ReportCondition condition, JoinReport[] joins) {
        if (joins != null) {
            for (JoinReport join : joins) {
                condition.addJoinReport(join);
            }
        }
    }

    private Optional<T> single(List<T> rows) {
        List<T> distinct = rows.stream().distinct().toList();
        if (distinct.size() > 1) {
            throw new IncorrectResultSizeDataAccessException(1, distinct.size());
        }
        return distinct.stream().findFirst();
    }

    private String requireIdAttribute() {
        if (idAttribute == null) {
            throw new IllegalArgumentException(type.getSimpleName()
                    + " has no single id attribute; query it with a condition instead");
        }
        return idAttribute;
    }

    private static void requireProjection(Class<?> projection) {
        if (projection == null) {
            throw new IllegalArgumentException("Projection type is null");
        }
    }

    /**
     * The name of the id attribute: the {@code @EmbeddedId}, or the single {@code @Id} that is not the
     * partition attribute (a partitioned table may have the date in its key). Null when there is none.
     */
    static String idAttribute(Class<?> type, String partitionAttribute) {
        List<String> ids = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (field.isAnnotationPresent(EmbeddedId.class)) {
                    return field.getName();
                }
                if (field.isAnnotationPresent(Id.class)) {
                    ids.add(field.getName());
                }
            }
            for (Method method : c.getDeclaredMethods()) {
                if (isId(method) && method.getParameterCount() == 0) {
                    String property = property(method.getName());
                    if (method.isAnnotationPresent(EmbeddedId.class)) {
                        return property;
                    }
                    ids.add(property);
                }
            }
        }
        if (ids.size() > 1 && partitionAttribute != null) {
            ids.remove(partitionAttribute);
        }
        return ids.size() == 1 ? ids.getFirst() : null;
    }

    private static boolean isId(AnnotatedElement element) {
        return element.isAnnotationPresent(Id.class) || element.isAnnotationPresent(EmbeddedId.class);
    }

    private static String property(String getter) {
        String name = getter.startsWith("get") ? getter.substring(3)
                : getter.startsWith("is") ? getter.substring(2) : getter;
        return Introspector.decapitalize(name);
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (field.getName().equals(name)) {
                    return field;
                }
            }
        }
        return null;
    }
}
