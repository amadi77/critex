package critex.core.model;

import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.metamodel.Attribute;
import lombok.Builder;
import lombok.Getter;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * A join from the queried entity (or from a parent join) to an association, with its own filter and
 * child joins.
 *
 * <p><strong>Fetch is opt-in.</strong> {@link #of} makes a plain join: it filters but loads nothing.
 * {@link #fetch} makes a fetch join: the association is loaded with the entity. A fetch join can only
 * sit under the query root or under another fetch join; a fetch under a plain join fails with
 * {@link IllegalArgumentException} when the query is built. Count, exists and projection queries
 * turn fetch joins into plain joins.
 *
 * <p>A dotted key ({@code "orders.lines"}) makes one join per segment, all with the same join type and
 * fetch flag. The object returned is the first segment, so a filter added to it applies to that
 * segment; to filter a deeper segment, build the levels with {@link #addJoin(JoinReport)}.
 *
 * <p>Two joins are equal when key and join type are equal. Adding an equal join merges it
 * ({@link #merge}).
 *
 * <p><strong>Joins are copied when added</strong> to a condition or to a parent join, so filters can
 * never leak from one query to another through a shared object. The object that was passed in becomes
 * read-only; changing it later fails with {@link IllegalStateException} instead of being ignored.
 */
@Getter
public class JoinReport {
    private final String key;
    private final JoinType joinType;
    private final ReportFilter filter;
    @Getter(lombok.AccessLevel.NONE)
    private final Set<JoinReport> innerJoin;
    private boolean fetch;
    @Getter(lombok.AccessLevel.NONE)
    private boolean sealed;

    /**
     * Builder and full constructor. Defaults: LEFT join, empty filter, no children, no fetch.
     * Filter and children belong to the first segment of a dotted key.
     */
    @Builder
    public JoinReport(String key, JoinType joinType, ReportFilter filter, Set<JoinReport> innerJoin, boolean fetch) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("A join needs an attribute name");
        }
        String[] segments = key.split("\\.");
        this.key = segments[0];
        this.joinType = joinType == null ? JoinType.LEFT : joinType;
        this.filter = filter == null ? new ReportFilter() : filter;
        this.innerJoin = new LinkedHashSet<>();
        this.fetch = fetch;
        if (innerJoin != null) {
            innerJoin.forEach(this::addJoin);
        }
        if (segments.length > 1) {
            String rest = key.substring(key.indexOf('.') + 1);
            addJoin(new JoinReport(rest, this.joinType, null, null, fetch));
        }
    }

    /** Plain LEFT join: filters, does not load the association. */
    public static JoinReport of(String key) {
        return new JoinReport(key, JoinType.LEFT, null, null, false);
    }

    /** Plain join of the given type. */
    public static JoinReport of(String key, JoinType joinType) {
        return new JoinReport(key, joinType, null, null, false);
    }

    /** Fetch join when {@code fetch} is true, plain join otherwise. */
    public static JoinReport of(String key, JoinType joinType, boolean fetch) {
        return new JoinReport(key, joinType, null, null, fetch);
    }

    public static JoinReport of(Attribute<?, ?> attribute) {
        return of(ConditionParameter.name(attribute));
    }

    public static JoinReport of(Attribute<?, ?> attribute, JoinType joinType) {
        return of(ConditionParameter.name(attribute), joinType);
    }

    /** LEFT fetch join: the association is loaded with the entity. */
    public static JoinReport fetch(String key) {
        return new JoinReport(key, JoinType.LEFT, null, null, true);
    }

    /** Fetch join of the given type. */
    public static JoinReport fetch(String key, JoinType joinType) {
        return new JoinReport(key, joinType, null, null, true);
    }

    public static JoinReport fetch(Attribute<?, ?> attribute) {
        return fetch(ConditionParameter.name(attribute));
    }

    public static JoinReport fetch(Attribute<?, ?> attribute, JoinType joinType) {
        return fetch(ConditionParameter.name(attribute), joinType);
    }

    /** The child joins, read-only. Add with {@link #addJoin}. */
    public Set<JoinReport> getInnerJoin() {
        return Collections.unmodifiableSet(innerJoin);
    }

    /**
     * Adds a copy of {@code join} as a child. If an equal child (same key and join type) already
     * exists, {@code join} is merged into it (see {@link #merge}). Returns this join, for chaining.
     * {@code join} itself is read-only afterwards.
     */
    public JoinReport addJoin(JoinReport join) {
        checkNotSealed();
        addTo(this.innerJoin, join);
        return this;
    }

    /** Adds a copy of {@code join} to {@code joins}, or merges it into the equal join there; returns that join. */
    static JoinReport addTo(Set<JoinReport> joins, JoinReport join) {
        if (join == null) {
            throw new IllegalArgumentException("Join is null");
        }
        JoinReport target = joins.stream().filter(join::equals).findFirst().orElse(null);
        if (target == null) {
            target = join.copy();
            joins.add(target);
        } else {
            target.merge(join);
        }
        if (target != join) {
            join.seal();
        }
        return target;
    }

    /** A deep copy that can be changed without changing this join. */
    public JoinReport copy() {
        JoinReport copy = new JoinReport(key, joinType, filter.copy(), null, fetch);
        innerJoin.forEach(child -> copy.innerJoin.add(child.copy()));
        return copy;
    }

    private void seal() {
        this.sealed = true;
        this.filter.seal();
        this.innerJoin.forEach(JoinReport::seal);
    }

    private void checkNotSealed() {
        if (sealed) {
            throw new IllegalStateException("Join '" + key + "' was already added, and joins are copied when added:"
                    + " change it first, or use the join that addJoinReport returns");
        }
    }

    /** Adds a plain child join (see {@link #of(String)}). */
    public JoinReport addJoin(String key) {
        return addJoin(JoinReport.of(key));
    }

    /** Adds a plain child join (see {@link #of(Attribute)}). */
    public JoinReport addJoin(Attribute<?, ?> attribute) {
        return addJoin(JoinReport.of(attribute));
    }

    /**
     * Merges an equal join into this one: its filter is added to this join's filter (both apply), its
     * children are merged recursively, and this join fetches if either did.
     *
     * @throws IllegalArgumentException if {@code other} is not equal to this join
     */
    public JoinReport merge(JoinReport other) {
        checkNotSealed();
        if (other == null || other == this) {
            return this;
        }
        if (!equals(other)) {
            throw new IllegalArgumentException("Cannot merge join '" + other.key + "' into join '" + key + "'");
        }
        this.filter.merge(other.filter);
        this.fetch = this.fetch || other.fetch;
        other.innerJoin.forEach(this::addJoin);
        return this;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        JoinReport that = (JoinReport) o;
        return Objects.equals(key, that.key) && Objects.equals(joinType, that.joinType);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, joinType);
    }
}
