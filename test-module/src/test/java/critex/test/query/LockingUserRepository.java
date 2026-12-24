package critex.test.query;

import critex.core.repo.LockingSpecificationExecutor;
import critex.test.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

interface LockingUserRepository extends JpaRepository<User, Long>, LockingSpecificationExecutor<User> {
}
