package critex.core.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JoinReportTest {

    @Test
    void aSharedJoinDoesNotCarryFiltersFromOneConditionToAnother() {
        JoinReport shared = JoinReport.of("posts");
        JoinReport filtered = JoinReport.of("posts");
        filtered.getFilter().addEqual("title", "first request");

        ReportCondition first = new ReportCondition();
        first.addJoinReport(shared);
        first.addJoinReport(filtered);
        first.addJoinReport(shared).getFilter().addEqual("content", "first request");
        ReportCondition second = new ReportCondition();
        second.addJoinReport(shared);

        assertEquals(2, first.getJoins().iterator().next().getFilter().getParameters().size());
        assertTrue(second.getJoins().iterator().next().getFilter().getParameters().isEmpty());
    }

    @Test
    void changingAJoinAfterItWasAddedFailsInsteadOfBeingIgnored() {
        JoinReport join = JoinReport.of("posts");
        ReportFilter or = new ReportFilter();
        join.getFilter().setOrFilter(or);
        new ReportCondition().addJoinReport(join);

        assertThrows(IllegalStateException.class, () -> join.getFilter().addEqual("title", "late"));
        assertThrows(IllegalStateException.class, () -> or.addEqual("title", "late"));
        assertThrows(IllegalStateException.class, () -> join.addJoin("comments"));
    }

    @Test
    void mergingJoinsKeepsTheirOrGroupsSeparate() {
        ReportCondition condition = new ReportCondition();
        for (String field : new String[]{"title", "content"}) {
            JoinReport join = JoinReport.of("posts");
            join.getFilter().setOrFilter(new ReportFilter().addEqual(field, "a").addEqual(field, "b"));
            condition.addJoinReport(join);
        }

        assertEquals(1, condition.getJoins().size());
        assertEquals(2, condition.getJoins().iterator().next().getFilter().getOrFilters().size());
    }

    @Test
    void aDottedPathMakesOneJoinPerLevel() {
        JoinReport posts = JoinReport.fetch("posts.comments.user");
        JoinReport comments = posts.getInnerJoin().iterator().next();
        JoinReport user = comments.getInnerJoin().iterator().next();

        assertEquals("posts", posts.getKey());
        assertEquals("comments", comments.getKey());
        assertEquals("user", user.getKey());
        assertTrue(posts.isFetch() && comments.isFetch() && user.isFetch());
    }
}
