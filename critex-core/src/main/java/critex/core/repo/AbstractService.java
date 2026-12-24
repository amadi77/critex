package critex.core.repo;

import critex.core.model.JoinReport;
import critex.core.model.PageRequestParam;
import critex.core.model.ReportCondition;
import critex.core.model.ReportFilter;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.*;

/**
 * Base class for a service that reads one entity through {@link ReportCondition}s. Every read goes
 * through a {@link SpecQuery}, so all of its rules apply here too.
 *
 * <ul>
 *   <li>Joins given as strings are <strong>fetch</strong> joins: the association is loaded with the
 *       entity. A paged read must not fetch a collection; it fails instead of paging in memory.</li>
 *   <li>Clients can sort only on {@link #sortableFields()}, which is empty by default.</li>
 *   <li>The {@code ...EqualConditions...} methods never drop a condition: a null value fails with
 *       {@link IllegalArgumentException} instead of matching every row.</li>
 * </ul>
 *
 * @author Ahmad Reza Mokhtari
 */
public abstract class AbstractService<T, R extends JpaSpecificationExecutor<T>> extends SpecificationGenerator<T> {

    protected R repository;

    private volatile SpecQuery<T> query;

    protected AbstractService(R repository) {
        this.repository = repository;
    }

    protected R getRepository() {
        return repository;
    }

    /** The fields a client may sort on. Override it to allow sorting; empty by default. */
    protected Set<String> sortableFields() {
        return Set.of();
    }

    /** The queries on this entity, for reads that have no method here. */
    protected SpecQuery<T> query() {
        SpecQuery<T> current = query;
        if (current == null) {
            current = SpecQuery.of(repository, getClazz(), sortableFields());
            query = current;
        }
        return current;
    }

    // ============= LISTS AND PAGES =============

    /** One page of rows, without a count query. */
    protected List<T> findAll(ReportCondition condition, PageRequestParam pageRequest) {
        return query().findAll(condition, pageRequest);
    }

    /** One page of rows with the given associations loaded, without a count query. */
    protected List<T> findAll(ReportCondition condition, PageRequestParam pageRequest, Collection<String> joins) {
        return findAll(withJoins(condition, toJoin(joins)), pageRequest);
    }

    /** One page of rows, with the total. */
    protected Page<T> findAllPage(ReportCondition condition, PageRequestParam pageRequest) {
        return query().findPage(condition, pageRequest);
    }

    /** One page of rows with the given associations loaded, with the total. */
    protected Page<T> findAllPage(ReportCondition condition, PageRequestParam pageRequest, Collection<String> joins) {
        return findAllPage(withJoins(condition, toJoin(joins)), pageRequest);
    }

    /** All matching rows as {@code clazz}. Unbounded. */
    protected <DTO> List<DTO> findAllDto(ReportCondition condition, Class<DTO> clazz) {
        return query().findAllDto(condition, clazz);
    }

    /** The ids of all matching rows, for an entity whose id attribute is named {@code id}. Unbounded. */
    protected List<Object> findAllId(ReportCondition condition) {
        return query().findAllDto(condition, IdView.class).stream().map(IdView::getId).toList();
    }

    // ============= COUNT AND EXISTS =============

    protected long count(ReportCondition condition) {
        return query().count(condition);
    }

    protected boolean exists(ReportCondition condition) {
        return query().exists(condition);
    }

    protected boolean exists(Map<String, Object> equalConditions) {
        return exists(equalTo(equalConditions));
    }

    // ============= SEARCH =============

    /** One page of rows where at least one of {@code searchFields} contains {@code searchText}. */
    protected List<T> search(String searchText, List<String> searchFields, PageRequestParam pageRequest) {
        return searchPage(searchText, searchFields, pageRequest).getContent();
    }

    /** As {@link #search}, with the total. */
    protected Page<T> searchPage(String searchText, List<String> searchFields, PageRequestParam pageRequest) {
        return query().search(new ReportCondition(), searchText, searchFields, pageRequest);
    }

    // ============= SINGLE ROWS =============

    /** The first matching row, if any; which one is undefined when several match. */
    protected Optional<T> findFirst(ReportCondition condition) {
        return findAll(condition, PageRequestParam.of(0, 1)).stream().findFirst();
    }

    /** The one matching row, if any; fails when more than one row matches. */
    protected Optional<T> findOne(ReportCondition condition) {
        return query().findOne(condition);
    }

    /** The row with this id and the given associations loaded, or null. */
    protected T getEntityById(Object id, Collection<String> joins) {
        return getEntityByIdInnerJoin(id, toJoin(joins));
    }

    /** The row with this id and the given joins, or null. */
    protected T getEntityByIdInnerJoin(Object id, Collection<JoinReport> joins) {
        if (id == null) {
            return null;
        }
        JoinReport[] array = joins == null ? new JoinReport[0] : joins.toArray(JoinReport[]::new);
        return query().findById(id, array).orElse(null);
    }

    protected Optional<T> getEntityOptionalById(Object id, Collection<String> joins) {
        return Optional.ofNullable(getEntityById(id, joins));
    }

    // ============= UNPAGED LISTS =============

    protected List<T> findAllByIds(List<Object> ids) {
        return query().findAllByIds(ids);
    }

    protected List<T> findAllByIds(List<Object> ids, Collection<String> joins) {
        return query().findAllByIds(ids, toJoin(joins).toArray(JoinReport[]::new));
    }

    protected List<T> getListByEqualConditions(Map<String, Object> conditions, Collection<String> joins) {
        return getListByEqualConditionsInnerJoin(conditions, toJoin(joins));
    }

    protected List<T> getListByEqualConditionsInnerJoin(Map<String, Object> conditions, Collection<JoinReport> joins) {
        return getListByConditionsInnerJoin(equalTo(conditions), joins);
    }

    protected List<T> getListByConditionsInnerJoin(ReportCondition condition, Collection<JoinReport> joins) {
        return query().findAll(withJoins(condition, joins));
    }

    /** The first matching row, or null. */
    protected T getByEqualConditionsInnerJoin(Map<String, Object> conditions, Collection<JoinReport> joins) {
        return getByConditionsInnerJoin(equalTo(conditions), joins);
    }

    /** The first matching row, or null. */
    protected T getByConditionsInnerJoin(ReportCondition condition, Collection<JoinReport> joins) {
        return getListByConditionsInnerJoin(condition, joins).stream().findFirst().orElse(null);
    }

    // ============= BUILDERS =============

    protected ReportCondition newCondition() {
        return new ReportCondition();
    }

    protected ReportFilter newFilter() {
        return new ReportFilter();
    }

    /** A LEFT fetch join. */
    protected JoinReport join(String path) {
        return JoinReport.fetch(path);
    }

    /** LEFT fetch joins. */
    protected List<JoinReport> joins(String... paths) {
        return toJoin(Arrays.asList(paths));
    }

    private static ReportCondition withJoins(ReportCondition condition, Collection<JoinReport> joins) {
        if (joins != null) {
            joins.forEach(condition::addJoinReport);
        }
        return condition;
    }

    private static ReportCondition equalTo(Map<String, Object> conditions) {
        ReportCondition condition = new ReportCondition();
        conditions.forEach(condition::addRequiredEqual);
        return condition;
    }

    /** Projection used by {@link #findAllId}. */
    public interface IdView {
        Object getId();
    }
}
