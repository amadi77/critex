package critex.core.model;

import jakarta.persistence.metamodel.Attribute;
import lombok.Builder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * A list of condition parameters joined with AND, plus any number of OR groups. The parameters of one
 * group are joined with OR, and the groups with AND:
 * {@code (p1 AND p2 ...) AND (o1 OR o2 ...) AND (q1 OR q2 ...)}.
 *
 * <p>An OR group is flat: a group that has OR groups of its own is rejected with
 * {@link IllegalArgumentException} when the query is built, never ignored.
 *
 * <p><strong>Null values are dropped.</strong> A parameter added through one of the optional
 * {@code add*} methods is skipped when its value is {@code null}, so optional list filters can be
 * passed straight through. For a condition that must always apply, such as tenant scoping
 * ({@code tenantId}), use {@link #addRequiredEqual} / {@link #addRequiredIn}, which throw instead.
 *
 * <p>Every method that takes a field name has an overload that takes a JPA metamodel attribute
 * ({@code Post_.title}); prefer it, the compiler then checks the name.
 */
public class ReportFilter {
    private final List<ConditionParameter> parameters;
    private final List<ReportFilter> orFilters = new ArrayList<>();
    private boolean sealed;

    public ReportFilter() {
        this(null, null);
    }

    @Builder
    private ReportFilter(List<ConditionParameter> parameters, ReportFilter orFilter) {
        this.parameters = parameters == null ? new ArrayList<>() : new ArrayList<>(parameters);
        if (orFilter != null) {
            this.orFilters.add(orFilter);
        }
    }

    /** The AND parameters, read-only. Add with the {@code add*} methods. */
    public List<ConditionParameter> getParameters() {
        return Collections.unmodifiableList(parameters);
    }

    /** The OR groups, read-only. Add with {@link #addOrFilter}. */
    public List<ReportFilter> getOrFilters() {
        return Collections.unmodifiableList(orFilters);
    }

    /** The first OR group, or null when there is none. */
    public ReportFilter getOrFilter() {
        return orFilters.isEmpty() ? null : orFilters.getFirst();
    }

    /** Replaces all OR groups with this one (null removes them) and returns this filter. */
    public ReportFilter setOrFilter(ReportFilter orFilter) {
        checkNotSealed();
        this.orFilters.clear();
        if (orFilter != null) {
            this.orFilters.add(orFilter);
        }
        return this;
    }

    /** Adds one more OR group, joined with AND to the groups already here. */
    public ReportFilter addOrFilter(ReportFilter orFilter) {
        checkNotSealed();
        if (orFilter == null) {
            throw new IllegalArgumentException("OR filter is null");
        }
        this.orFilters.add(orFilter);
        return this;
    }

    /**
     * Adds the parameters and the OR groups of {@code other} to this filter. The groups stay separate,
     * so merging only ever narrows the result. {@code other} is not changed.
     */
    public ReportFilter merge(ReportFilter other) {
        checkNotSealed();
        if (other == null || other == this) {
            return this;
        }
        this.parameters.addAll(other.parameters);
        other.orFilters.forEach(group -> this.orFilters.add(group.copy()));
        return this;
    }

    /** A deep copy that can be changed without changing this filter. */
    public ReportFilter copy() {
        return new ReportFilter().merge(this);
    }

    /** Makes later changes fail: see {@link JoinReport#addJoin(JoinReport)}. */
    void seal() {
        this.sealed = true;
        this.orFilters.forEach(ReportFilter::seal);
    }

    private void checkNotSealed() {
        if (sealed) {
            throw new IllegalStateException("This filter belongs to a join that was already added, and joins are copied"
                    + " when added: change the filter first, or use the join that addJoinReport returns");
        }
    }

    public ReportFilter addConditionParameter(ConditionParameter parameter) {
        checkNotSealed();
        if (parameter == null) {
            throw new IllegalArgumentException("Condition parameter is null");
        }
        this.parameters.add(parameter);
        return this;
    }

    private ReportFilter add(String key, Object value, Operator operator) {
        return addConditionParameter(ConditionParameter.of(key, value, operator));
    }

    private static String name(Attribute<?, ?> attribute) {
        return ConditionParameter.name(attribute);
    }

    // ---- equality ----

    /** Optional: skipped when {@code value} is null. */
    public ReportFilter addEqual(String key, Object value) {
        return add(key, value, Operator.EQUALS);
    }

    /** Optional: skipped when {@code value} is null. */
    public ReportFilter addEqual(Attribute<?, ?> attribute, Object value) {
        return addEqual(name(attribute), value);
    }

    /**
     * Required equality condition: never dropped.
     *
     * @throws IllegalArgumentException if {@code value} is null
     */
    public ReportFilter addRequiredEqual(String key, Object value) {
        if (value == null) {
            throw new IllegalArgumentException("Required condition '" + key + "' has a null value");
        }
        return addEqual(key, value);
    }

    /** @see #addRequiredEqual(String, Object) */
    public ReportFilter addRequiredEqual(Attribute<?, ?> attribute, Object value) {
        return addRequiredEqual(name(attribute), value);
    }

    public ReportFilter addEqualIgnoreCase(String key, Object value) {
        return add(key, value, Operator.EQUALS_IGNORE_CASE);
    }

    public ReportFilter addNotEqual(String key, Object value) {
        return add(key, value, Operator.NOT_EQUALS);
    }

    public ReportFilter addNotEqual(Attribute<?, ?> attribute, Object value) {
        return addNotEqual(name(attribute), value);
    }

    // ---- IN ----

    /** Optional: skipped when {@code values} is null. An empty collection matches nothing. */
    public ReportFilter addIn(String key, Collection<?> values) {
        return add(key, values, Operator.IN);
    }

    /** Optional: skipped when {@code values} is null. An empty collection matches nothing. */
    public ReportFilter addIn(Attribute<?, ?> attribute, Collection<?> values) {
        return addIn(name(attribute), values);
    }

    /**
     * Required IN condition: never dropped.
     *
     * @throws IllegalArgumentException if {@code values} is null or empty
     */
    public ReportFilter addRequiredIn(String key, Collection<?> values) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("Required condition '" + key + "' has no values");
        }
        return addIn(key, values);
    }

    /** @see #addRequiredIn(String, Collection) */
    public ReportFilter addRequiredIn(Attribute<?, ?> attribute, Collection<?> values) {
        return addRequiredIn(name(attribute), values);
    }

    public ReportFilter addNotIn(String key, Collection<?> values) {
        return add(key, values, Operator.NOT_IN);
    }

    public ReportFilter addNotIn(Attribute<?, ?> attribute, Collection<?> values) {
        return addNotIn(name(attribute), values);
    }

    // ---- numeric comparisons ----

    public ReportFilter addGreaterThan(String key, Object value) {
        return add(key, value, Operator.GREATER_THAN);
    }

    public ReportFilter addGreaterThan(Attribute<?, ?> attribute, Object value) {
        return addGreaterThan(name(attribute), value);
    }

    public ReportFilter addLessThan(String key, Object value) {
        return add(key, value, Operator.LESS_THAN);
    }

    public ReportFilter addLessThan(Attribute<?, ?> attribute, Object value) {
        return addLessThan(name(attribute), value);
    }

    public ReportFilter addGreaterEquals(String key, Object value) {
        return add(key, value, Operator.GREATER_EQUALS);
    }

    public ReportFilter addLessEquals(String key, Object value) {
        return add(key, value, Operator.LESS_EQUALS);
    }

    public <N extends Number> ReportFilter addMax(String key, N value) {
        return add(key, value, Operator.LESS_EQUALS);
    }

    public <N extends Number> ReportFilter addMax(Attribute<?, ?> attribute, N value) {
        return addMax(name(attribute), value);
    }

    public <N extends Number> ReportFilter addMin(String key, N value) {
        return add(key, value, Operator.GREATER_EQUALS);
    }

    public <N extends Number> ReportFilter addMin(Attribute<?, ?> attribute, N value) {
        return addMin(name(attribute), value);
    }

    /** {@code min <= key <= max}; each bound is optional (dropped when null). */
    public <N extends Number> ReportFilter addNumericRange(String key, N min, N max) {
        return addMin(key, min).addMax(key, max);
    }

    public <N extends Number> ReportFilter addNumericRange(Attribute<?, ?> attribute, N min, N max) {
        return addNumericRange(name(attribute), min, max);
    }

    // ---- date (or any Comparable) comparisons ----

    public ReportFilter addMaxDate(String key, Object value) {
        return add(key, value, Operator.LESS_EQUALS_TIME);
    }

    public ReportFilter addMaxDate(Attribute<?, ?> attribute, Object value) {
        return addMaxDate(name(attribute), value);
    }

    public ReportFilter addMinDate(String key, Object value) {
        return add(key, value, Operator.GREATER_EQUALS_TIME);
    }

    public ReportFilter addMinDate(Attribute<?, ?> attribute, Object value) {
        return addMinDate(name(attribute), value);
    }

    public ReportFilter addGreaterThanDate(String key, Object value) {
        return add(key, value, Operator.GREATER_THAN_TIME);
    }

    public ReportFilter addGreaterThanDate(Attribute<?, ?> attribute, Object value) {
        return addGreaterThanDate(name(attribute), value);
    }

    public ReportFilter addLessThanDate(String key, Object value) {
        return add(key, value, Operator.LESS_THAN_TIME);
    }

    public ReportFilter addLessThanDate(Attribute<?, ?> attribute, Object value) {
        return addLessThanDate(name(attribute), value);
    }

    /** {@code start <= key <= end}; each bound is optional (dropped when null). */
    public ReportFilter addDateRange(String key, Object startDate, Object endDate) {
        return addMinDate(key, startDate).addMaxDate(key, endDate);
    }

    public ReportFilter addDateRange(Attribute<?, ?> attribute, Object startDate, Object endDate) {
        return addDateRange(name(attribute), startDate, endDate);
    }

    /**
     * {@code start <= key <= end}. Dropped when both bounds are null; building a query with only one
     * null bound fails (use {@link #addMinDate} / {@link #addMaxDate} for open ranges).
     */
    public ReportFilter addBetween(String key, Object startValue, Object endValue) {
        return add(key, new Object[]{startValue, endValue}, Operator.BETWEEN);
    }

    public ReportFilter addBetween(Attribute<?, ?> attribute, Object startValue, Object endValue) {
        return addBetween(name(attribute), startValue, endValue);
    }

    public ReportFilter addNotBetween(String key, Object startValue, Object endValue) {
        return add(key, new Object[]{startValue, endValue}, Operator.NOT_BETWEEN);
    }

    // ---- text ----

    /** Contains {@code value}; wildcards in {@code value} are escaped. */
    public ReportFilter addLike(String key, String value) {
        return add(key, value, Operator.LIKE);
    }

    public ReportFilter addLike(Attribute<?, ?> attribute, String value) {
        return addLike(name(attribute), value);
    }

    public ReportFilter addLikeIgnoreCase(String key, String value) {
        return add(key, value, Operator.LIKE_IGNORE_CASE);
    }

    public ReportFilter addLikeIgnoreCase(Attribute<?, ?> attribute, String value) {
        return addLikeIgnoreCase(name(attribute), value);
    }

    /** Contains {@code value}; wildcards in {@code value} are escaped. */
    public ReportFilter addContains(String key, String value) {
        return add(key, value, Operator.CONTAINS);
    }

    public ReportFilter addContains(Attribute<?, ?> attribute, String value) {
        return addContains(name(attribute), value);
    }

    public ReportFilter addNotContains(String key, String value) {
        return add(key, value, Operator.NOT_CONTAINS);
    }

    public ReportFilter addNotContains(Attribute<?, ?> attribute, String value) {
        return addNotContains(name(attribute), value);
    }

    public ReportFilter addContainsIgnoreCase(String key, String value) {
        return add(key, value, Operator.CONTAINS_IGNORE_CASE);
    }

    public ReportFilter addContainsIgnoreCase(Attribute<?, ?> attribute, String value) {
        return addContainsIgnoreCase(name(attribute), value);
    }

    public ReportFilter addNotContainsIgnoreCase(String key, String value) {
        return add(key, value, Operator.NOT_CONTAINS_IGNORE_CASE);
    }

    public ReportFilter addNotContainsIgnoreCase(Attribute<?, ?> attribute, String value) {
        return addNotContainsIgnoreCase(name(attribute), value);
    }

    public ReportFilter addStartsWith(String key, String value) {
        return add(key, value, Operator.STARTS_WITH);
    }

    public ReportFilter addStartsWith(Attribute<?, ?> attribute, String value) {
        return addStartsWith(name(attribute), value);
    }

    public ReportFilter addEndsWith(String key, String value) {
        return add(key, value, Operator.ENDS_WITH);
    }

    public ReportFilter addEndsWith(Attribute<?, ?> attribute, String value) {
        return addEndsWith(name(attribute), value);
    }

    public ReportFilter addStartsWithIgnoreCase(String key, String value) {
        return add(key, value, Operator.STARTS_WITH_IGNORE_CASE);
    }

    public ReportFilter addEndsWithIgnoreCase(String key, String value) {
        return add(key, value, Operator.ENDS_WITH_IGNORE_CASE);
    }

    // ---- null and collections ----

    public ReportFilter addNull(String key) {
        return add(key, null, Operator.NULL);
    }

    public ReportFilter addNull(Attribute<?, ?> attribute) {
        return addNull(name(attribute));
    }

    public ReportFilter addNotNull(String key) {
        return add(key, null, Operator.NOT_NULL);
    }

    public ReportFilter addNotNull(Attribute<?, ?> attribute) {
        return addNotNull(name(attribute));
    }

    public ReportFilter addIsEmpty(String key) {
        return add(key, null, Operator.IS_EMPTY);
    }

    public ReportFilter addIsNotEmpty(String key) {
        return add(key, null, Operator.IS_NOT_EMPTY);
    }

    public ReportFilter addSizeEquals(String key, Integer size) {
        return add(key, size, Operator.SIZE_EQUALS);
    }

    public ReportFilter addSizeGreaterThan(String key, Integer size) {
        return add(key, size, Operator.SIZE_GREATER_THAN);
    }

    public ReportFilter addSizeLessThan(String key, Integer size) {
        return add(key, size, Operator.SIZE_LESS_THAN);
    }

    public ReportFilter addSizeGreaterEquals(String key, Integer size) {
        return add(key, size, Operator.SIZE_GREATER_EQUALS);
    }

    public ReportFilter addSizeLessEquals(String key, Integer size) {
        return add(key, size, Operator.SIZE_LESS_EQUALS);
    }
}
