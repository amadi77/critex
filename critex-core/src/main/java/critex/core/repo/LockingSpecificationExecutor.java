package critex.core.repo;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.NoRepositoryBean;

import java.util.Optional;

/**
 * A {@link JpaSpecificationExecutor} whose single-result finder acquires a
 * {@code PESSIMISTIC_WRITE} row lock. Only {@link #findOne(Specification)} is overridden,
 * so ordinary reads through the standard executor methods stay unlocked; callers opt into
 * locking explicitly, inside a transaction:
 * {@code repository.findOne(Specifications.byId(id))}.
 *
 * <p>Use for low-contention rows where concurrent changes to the same row must serialize rather
 * than fail on optimistic-lock conflicts.
 *
 * <p><strong>Not for heavily contended rows.</strong> Read-lock-write on a row that many transactions
 * update (a counter, a running total) serializes them all behind the lock. Update such a row with a
 * single statement instead: {@code UPDATE ... SET total = total + :amount WHERE ...}.
 */
@NoRepositoryBean
public interface LockingSpecificationExecutor<T> extends JpaSpecificationExecutor<T> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Override
    Optional<T> findOne(Specification<T> spec);
}
