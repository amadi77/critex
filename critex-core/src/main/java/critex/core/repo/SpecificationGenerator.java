package critex.core.repo;

import critex.core.model.JoinReport;
import critex.core.model.Parameterized;
import critex.core.model.ReportCondition;
import org.springframework.data.jpa.domain.Specification;

import java.util.Collection;
import java.util.List;

/**
 * Base class for code that needs the {@link Specification} of a {@link ReportCondition}, for example to
 * combine it with a specification of its own. The predicates are built by {@link Specifications}.
 */
public abstract class SpecificationGenerator<T> extends Parameterized<T> {

    protected Specification<T> toPredicate(ReportCondition condition) {
        return Specifications.of(condition);
    }

    /** One LEFT fetch join per path; a dotted path ({@code "comments.user"}) fetches each level. */
    protected List<JoinReport> toJoin(Collection<String> paths) {
        return paths == null ? List.of() : paths.stream().map(JoinReport::fetch).toList();
    }
}
