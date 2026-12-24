package critex.test.service;

import critex.core.model.JoinReport;
import critex.core.model.PageRequestParam;
import critex.core.model.ReportCondition;
import critex.core.repo.AbstractService;
import critex.test.dto.filter.UserFilter;
import critex.test.entity.User;
import critex.test.repository.UserRepository;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

import java.util.Set;

@Service
public class UserService extends AbstractService<User, UserRepository> {

    public UserService(UserRepository repository) {
        super(repository);
    }

    @Override
    protected Set<String> sortableFields() {
        return Set.of("id", "username");
    }

    public ReportCondition generateReport(UserFilter filter) {
        ReportCondition condition = new ReportCondition();
        condition.addContainsIgnoreCase("username", filter.getUsername());
        condition.addContainsIgnoreCase("email", filter.getEmail());

        // Filter on the posts of the user without loading them. The join is added only when the filter is
        // used, because an inner join would drop the users without posts.
        if (filter.getPostTitle() != null) {
            JoinReport posts = JoinReport.of("posts", JoinType.INNER);
            posts.getFilter().addLike("title", filter.getPostTitle());
            condition.addJoinReport(posts);
            condition.setDistinct(true); // one row per user, not one per matching post
        }
        return condition;
    }

    public User findById(Long id) {
        return getEntityById(id, null);
    }

    public Page<User> getAll(ReportCondition condition, PageRequestParam pageRequest) {
        return findAllPage(condition, pageRequest);
    }

    public User save(User user) {
        return repository.save(user);
    }

    public void deleteById(Long id) {
        repository.deleteById(id);
    }
}
