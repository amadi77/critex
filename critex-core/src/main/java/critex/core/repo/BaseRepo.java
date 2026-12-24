package critex.core.repo;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.hibernate.Session;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;

/**
 * Base class for custom repositories: the {@link EntityManager}, HQL/SQL query helpers, counts and
 * updates.
 *
 * <p>To count rows, write an explicit count query ({@code select count(*) ...}) and run it with
 * {@link #querySqlScalar}, or run an explicit HQL count query yourself. There is no HQL count
 * helper: {@code Query.getMaxResults()} is the page limit, not a row count.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public abstract class BaseRepo {

    @PersistenceContext
    private EntityManager entityManager;

    public EntityManager getEntityManager() {
        return entityManager;
    }

    /**
     * Returns the Hibernate {@link Session} backing the current <em>transactional</em>
     * persistence context.
     *
     * <p><strong>Must only be called inside an active transaction.</strong> {@code entityManager}
     * here is Spring's shared {@code @PersistenceContext} proxy. With no transaction in progress
     * the proxy creates a throwaway {@code EntityManager} per call and is responsible for closing
     * it — but it can only do that for work routed <em>through</em> the proxy (it wraps the
     * {@code Query} objects it hands back so it can close the EntityManager once the result is
     * consumed). {@code unwrap(Session.class)} returns the raw Hibernate {@code Session}; queries
     * built on it bypass the proxy entirely, so the {@code EntityManager} is never closed and its
     * JDBC connection is never returned to the pool. Every such call permanently loses one
     * connection from HikariCP.
     *
     * <p>A handful of such calls is enough to exhaust a small connection pool. Inside a transaction the proxy
     * delegates to the thread-bound transactional EntityManager, whose lifecycle (and connection
     * release) Spring owns, so unwrapping is safe.
     *
     * <p>The guard below fails fast rather than leaking, so a missing {@code @Transactional} shows
     * up immediately in development instead of as a slow pool bleed later.
     *
     * @throws IllegalStateException if no transaction is active
     */
    public Session getSession() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "BaseRepo.getSession() was called outside a transaction, which permanently leaks a "
                            + "JDBC connection. Annotate the calling repository/service method with "
                            + "@Transactional (use readOnly = true for queries), or build the query via "
                            + "getEntityManager() instead.");
        }
        return getEntityManager().unwrap(Session.class);
    }

    public <T> List<T> queryHql(Query query, Map<String, Object> param, Class<T> clazz) {
        param.forEach(query::setParameter);
        return (List<T>) query.getResultList();
    }

    public <T> List<T> queryHql(Query query, Map<String, Object> param, Pageable pageable, Class<T> clazz) {
        param.forEach(query::setParameter);

        query.setFirstResult((int) pageable.getOffset());
        query.setMaxResults(pageable.getPageSize());

        return (List<T>) query.getResultList();
    }

    public <T> List<T> querySql(org.hibernate.query.Query query, Map<String, Object> param, Class<T> clazz) {
        param.forEach(query::setParameter);
        return (List<T>) query.getResultList();
    }

    /**
     * Executes a native query that already selects a single numeric value (e.g.
     * {@code SELECT count(*) ...}) and returns it.
     */
    public long querySqlScalar(org.hibernate.query.Query<? extends Number> query, Map<String, Object> param) {
        param.forEach(query::setParameter);
        Number result = query.getSingleResult();
        return result == null ? 0L : result.longValue();
    }

    public long updateSql(org.hibernate.query.Query query, Map<String, Object> param) {
        param.forEach(query::setParameter);
        return query.executeUpdate();
    }

    public int updateHql(Query query, Map<String, Object> param) {
        param.forEach(query::setParameter);
        return query.executeUpdate();
    }

    public int deleteHql(Query query, Map<String, Object> param) {
        param.forEach(query::setParameter);
        return query.executeUpdate();
    }

}
