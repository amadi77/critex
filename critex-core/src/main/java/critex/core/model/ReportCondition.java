package critex.core.model;

import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.metamodel.Attribute;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A query condition built fluently and turned into a JPA specification by
 * {@code critex.core.repo.Specifications}:
 * a main {@link ReportFilter} (AND, plus OR groups), joins and a distinct flag.
 *
 * <p><strong>Null values are dropped.</strong> A condition added through one of the optional
 * {@code add*} methods (for example {@link #addEqual}, {@link #addIn}) is skipped when its value is
 * {@code null}, so optional list filters can be passed straight through. Never use them for a
 * condition that must always apply, such as tenant scoping ({@code tenantId}): use
 * {@link #addRequiredEqual} / {@link #addRequiredIn}, which throw instead.
 *
 * <p>Joins: {@link #addJoinReport(String)} adds a plain join, {@link #addFetch(String)} a fetch join
 * (see {@link JoinReport}). Adding a join equal to an existing one merges them.
 *
 * <p>Every method that takes a field name has an overload that takes a JPA metamodel attribute
 * ({@code Post_.title}); prefer it, the compiler then checks the name.
 */
public class ReportCondition {
    private final ReportFilter filter = new ReportFilter();
    private final Set<JoinReport> joins = new LinkedHashSet<>();
    private boolean distinct;

    /** The main filter. Its parameters are joined with AND. */
    public ReportFilter getFilter() {
        return filter;
    }

    /** The top-level joins, read-only. Add with {@link #addJoinReport} / {@link #addFetch}. */
    public Set<JoinReport> getJoins() {
        return Collections.unmodifiableSet(joins);
    }

    public boolean isDistinct() {
        return distinct;
    }

    /** Asks for {@code select distinct}; needed when a plain to-many join would repeat rows. */
    public ReportCondition setDistinct(boolean distinct) {
        this.distinct = distinct;
        return this;
    }

    /** Replaces the OR groups of the main filter with this one. */
    public ReportCondition setOrFilter(ReportFilter orFilter) {
        this.filter.setOrFilter(orFilter);
        return this;
    }

    /** Adds one more OR group to the main filter, joined with AND to the groups already there. */
    public ReportCondition addOrFilter(ReportFilter orFilter) {
        this.filter.addOrFilter(orFilter);
        return this;
    }

    private ReportCondition add(String key, Object value, Operator operator) {
        this.filter.addConditionParameter(ConditionParameter.of(key, value, operator));
        return this;
    }

    private static String name(Attribute<?, ?> attribute) {
        return ConditionParameter.name(attribute);
    }

    // ---- equality ----

    /** Optional: skipped when {@code value} is null. */
    public ReportCondition addEqual(String key, Object value) {
        return add(key, value, Operator.EQUALS);
    }

    /** Optional: skipped when {@code value} is null. */
    public ReportCondition addEqual(Attribute<?, ?> attribute, Object value) {
        return addEqual(name(attribute), value);
    }

    /**
     * Required equality condition: never dropped.
     *
     * @throws IllegalArgumentException if {@code value} is null
     */
    public ReportCondition addRequiredEqual(String key, Object value) {
        this.filter.addRequiredEqual(key, value);
        return this;
    }

    /** @see #addRequiredEqual(String, Object) */
    public ReportCondition addRequiredEqual(Attribute<?, ?> attribute, Object value) {
        return addRequiredEqual(name(attribute), value);
    }

    public ReportCondition addNotEqual(String key, Object value) {
        return add(key, value, Operator.NOT_EQUALS);
    }

    public ReportCondition addNotEqual(Attribute<?, ?> attribute, Object value) {
        return addNotEqual(name(attribute), value);
    }

    // ---- IN ----

    /** Optional: skipped when {@code values} is null. An empty collection matches nothing. */
    public ReportCondition addIn(String key, Collection<?> values) {
        return add(key, values, Operator.IN);
    }

    /** Optional: skipped when {@code values} is null. An empty collection matches nothing. */
    public ReportCondition addIn(Attribute<?, ?> attribute, Collection<?> values) {
        return addIn(name(attribute), values);
    }

    /**
     * Required IN condition: never dropped.
     *
     * @throws IllegalArgumentException if {@code values} is null or empty
     */
    public ReportCondition addRequiredIn(String key, Collection<?> values) {
        this.filter.addRequiredIn(key, values);
        return this;
    }

    /** @see #addRequiredIn(String, Collection) */
    public ReportCondition addRequiredIn(Attribute<?, ?> attribute, Collection<?> values) {
        return addRequiredIn(name(attribute), values);
    }

    public ReportCondition addNotIn(String key, Collection<?> values) {
        return add(key, values, Operator.NOT_IN);
    }

    public ReportCondition addNotIn(Attribute<?, ?> attribute, Collection<?> values) {
        return addNotIn(name(attribute), values);
    }

    // ---- numeric comparisons ----

    public <N extends Number> ReportCondition addMax(String key, N value) {
        return add(key, value, Operator.LESS_EQUALS);
    }

    public <N extends Number> ReportCondition addMax(Attribute<?, ?> attribute, N value) {
        return addMax(name(attribute), value);
    }

    public <N extends Number> ReportCondition addMin(String key, N value) {
        return add(key, value, Operator.GREATER_EQUALS);
    }

    public <N extends Number> ReportCondition addMin(Attribute<?, ?> attribute, N value) {
        return addMin(name(attribute), value);
    }

    public ReportCondition addGreaterThan(String key, Object value) {
        return add(key, value, Operator.GREATER_THAN);
    }

    public ReportCondition addGreaterThan(Attribute<?, ?> attribute, Object value) {
        return addGreaterThan(name(attribute), value);
    }

    public ReportCondition addLessThan(String key, Object value) {
        return add(key, value, Operator.LESS_THAN);
    }

    public ReportCondition addLessThan(Attribute<?, ?> attribute, Object value) {
        return addLessThan(name(attribute), value);
    }

    /** {@code min <= key <= max}; each bound is optional (dropped when null). */
    public <N extends Number> ReportCondition addNumericRange(String key, N min, N max) {
        return addMin(key, min).addMax(key, max);
    }

    public <N extends Number> ReportCondition addNumericRange(Attribute<?, ?> attribute, N min, N max) {
        return addNumericRange(name(attribute), min, max);
    }

    // ---- date (or any Comparable) comparisons ----

    public ReportCondition addMaxDate(String key, Object value) {
        return add(key, value, Operator.LESS_EQUALS_TIME);
    }

    public ReportCondition addMaxDate(Attribute<?, ?> attribute, Object value) {
        return addMaxDate(name(attribute), value);
    }

    public ReportCondition addMinDate(String key, Object value) {
        return add(key, value, Operator.GREATER_EQUALS_TIME);
    }

    public ReportCondition addMinDate(Attribute<?, ?> attribute, Object value) {
        return addMinDate(name(attribute), value);
    }

    public ReportCondition addGreaterThanDate(String key, Object value) {
        return add(key, value, Operator.GREATER_THAN_TIME);
    }

    public ReportCondition addGreaterThanDate(Attribute<?, ?> attribute, Object value) {
        return addGreaterThanDate(name(attribute), value);
    }

    public ReportCondition addLessThanDate(String key, Object value) {
        return add(key, value, Operator.LESS_THAN_TIME);
    }

    public ReportCondition addLessThanDate(Attribute<?, ?> attribute, Object value) {
        return addLessThanDate(name(attribute), value);
    }

    /** {@code start <= key <= end}; each bound is optional (dropped when null). */
    public ReportCondition addDateRange(String key, Object startDate, Object endDate) {
        return addMinDate(key, startDate).addMaxDate(key, endDate);
    }

    public ReportCondition addDateRange(Attribute<?, ?> attribute, Object startDate, Object endDate) {
        return addDateRange(name(attribute), startDate, endDate);
    }

    /**
     * {@code start <= key <= end}. Dropped when both bounds are null; building a query with only one
     * null bound fails (use {@link #addMinDate} / {@link #addMaxDate} for open ranges).
     */
    public ReportCondition addBetween(String key, Object startValue, Object endValue) {
        return add(key, new Object[]{startValue, endValue}, Operator.BETWEEN);
    }

    public ReportCondition addBetween(Attribute<?, ?> attribute, Object startValue, Object endValue) {
        return addBetween(name(attribute), startValue, endValue);
    }

    public ReportCondition addNotBetween(String key, Object startValue, Object endValue) {
        return add(key, new Object[]{startValue, endValue}, Operator.NOT_BETWEEN);
    }

    // ---- text ----

    /** Contains {@code value}; wildcards in {@code value} are escaped. */
    public ReportCondition addLike(String key, String value) {
        return add(key, value, Operator.LIKE);
    }

    public ReportCondition addLike(Attribute<?, ?> attribute, String value) {
        return addLike(name(attribute), value);
    }

    public ReportCondition addLikeIgnoreCase(String key, String value) {
        return add(key, value, Operator.LIKE_IGNORE_CASE);
    }

    public ReportCondition addLikeIgnoreCase(Attribute<?, ?> attribute, String value) {
        return addLikeIgnoreCase(name(attribute), value);
    }

    /** Contains {@code value}; wildcards in {@code value} are escaped. */
    public ReportCondition addContains(String key, String value) {
        return add(key, value, Operator.CONTAINS);
    }

    public ReportCondition addContains(Attribute<?, ?> attribute, String value) {
        return addContains(name(attribute), value);
    }

    public ReportCondition addNotContains(String key, String value) {
        return add(key, value, Operator.NOT_CONTAINS);
    }

    public ReportCondition addNotContains(Attribute<?, ?> attribute, String value) {
        return addNotContains(name(attribute), value);
    }

    public ReportCondition addContainsIgnoreCase(String key, String value) {
        return add(key, value, Operator.CONTAINS_IGNORE_CASE);
    }

    public ReportCondition addContainsIgnoreCase(Attribute<?, ?> attribute, String value) {
        return addContainsIgnoreCase(name(attribute), value);
    }

    public ReportCondition addNotContainsIgnoreCase(String key, String value) {
        return add(key, value, Operator.NOT_CONTAINS_IGNORE_CASE);
    }

    public ReportCondition addNotContainsIgnoreCase(Attribute<?, ?> attribute, String value) {
        return addNotContainsIgnoreCase(name(attribute), value);
    }

    public ReportCondition addStartsWith(String key, String value) {
        return add(key, value, Operator.STARTS_WITH);
    }

    public ReportCondition addStartsWith(Attribute<?, ?> attribute, String value) {
        return addStartsWith(name(attribute), value);
    }

    public ReportCondition addEndsWith(String key, String value) {
        return add(key, value, Operator.ENDS_WITH);
    }

    public ReportCondition addEndsWith(Attribute<?, ?> attribute, String value) {
        return addEndsWith(name(attribute), value);
    }

    public ReportCondition addStartsWithIgnoreCase(String key, String value) {
        return add(key, value, Operator.STARTS_WITH_IGNORE_CASE);
    }

    public ReportCondition addEndsWithIgnoreCase(String key, String value) {
        return add(key, value, Operator.ENDS_WITH_IGNORE_CASE);
    }

    // ---- null and collections ----

    public ReportCondition addNull(String key) {
        return add(key, null, Operator.NULL);
    }

    public ReportCondition addNull(Attribute<?, ?> attribute) {
        return addNull(name(attribute));
    }

    public ReportCondition addNotNull(String key) {
        return add(key, null, Operator.NOT_NULL);
    }

    public ReportCondition addNotNull(Attribute<?, ?> attribute) {
        return addNotNull(name(attribute));
    }

    public ReportCondition addIsEmpty(String key) {
        return add(key, null, Operator.IS_EMPTY);
    }

    public ReportCondition addIsNotEmpty(String key) {
        return add(key, null, Operator.IS_NOT_EMPTY);
    }

    public ReportCondition addSizeEquals(String key, Integer size) {
        return add(key, size, Operator.SIZE_EQUALS);
    }

    public ReportCondition addSizeGreaterThan(String key, Integer size) {
        return add(key, size, Operator.SIZE_GREATER_THAN);
    }

    public ReportCondition addSizeLessThan(String key, Integer size) {
        return add(key, size, Operator.SIZE_LESS_THAN);
    }

    public ReportCondition addSizeGreaterEquals(String key, Integer size) {
        return add(key, size, Operator.SIZE_GREATER_EQUALS);
    }

    public ReportCondition addSizeLessEquals(String key, Integer size) {
        return add(key, size, Operator.SIZE_LESS_EQUALS);
    }

    // ---- joins ----

    /**
     * Adds a copy of {@code joinReport}, or merges it into an equal join already here (see
     * {@link JoinReport#merge}). Returns the join that is in this condition.
     *
     * <p>Because of the copy, one {@code JoinReport} (for example a constant) can safely be added to
     * many conditions. The object passed in is read-only afterwards: change the returned join instead.
     */
    public JoinReport addJoinReport(JoinReport joinReport) {
        return JoinReport.addTo(joins, joinReport);
    }

    /** Adds a plain join of the given type; a dotted path ({@code "orders.lines"}) joins each level. */
    public JoinReport addJoinReport(String path, JoinType joinType) {
        return addJoinReport(JoinReport.of(path, joinType));
    }

    /** Adds a plain LEFT join; a dotted path ({@code "orders.lines"}) joins each level. */
    public JoinReport addJoinReport(String path) {
        return addJoinReport(JoinReport.of(path));
    }

    public JoinReport addJoinReport(Attribute<?, ?> attribute) {
        return addJoinReport(JoinReport.of(attribute));
    }

    public JoinReport addJoinReport(Attribute<?, ?> attribute, JoinType joinType) {
        return addJoinReport(JoinReport.of(attribute, joinType));
    }

    /** Adds a LEFT fetch join; a dotted path ({@code "orders.lines"}) fetches each level. */
    public JoinReport addFetch(String path) {
        return addJoinReport(JoinReport.fetch(path));
    }

    public JoinReport addFetch(String path, JoinType joinType) {
        return addJoinReport(JoinReport.fetch(path, joinType));
    }

    public JoinReport addFetch(Attribute<?, ?> attribute) {
        return addJoinReport(JoinReport.fetch(attribute));
    }
}
