package critex.test.query;

import critex.core.model.JoinReport;
import critex.core.model.PageRequestParam;
import critex.core.model.ReportCondition;
import critex.core.model.ReportFilter;
import critex.core.repo.SpecQuery;
import critex.test.entity.Comment;
import critex.test.entity.Post;
import critex.test.entity.User;
import critex.test.repository.PostRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.JoinType;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The query rules, checked against a real database. */
@SpringBootTest
@Transactional
class SpecQueryTest {

    private static final PageRequestParam PAGE = PageRequestParam.of(0, 10);

    @Autowired
    private LockingUserRepository users;
    @Autowired
    private PostRepository postRepository;
    @Autowired
    private EntityManager em;

    private SpecQuery<User> query;
    private SpecQuery<Post> posts;
    private User ann;
    private Post annPost;

    /** ann: two posts titled "java" (comments "good", "bad"); bob: one titled "java"; "100%_done": no posts. */
    @BeforeEach
    void setUp() {
        em.createQuery("delete from CommentReply").executeUpdate();
        em.createQuery("delete from Comment").executeUpdate();
        em.createQuery("delete from Post").executeUpdate();
        em.createQuery("delete from User").executeUpdate();
        query = SpecQuery.of(users, User.class, Set.of("username"));
        posts = SpecQuery.of(postRepository, Post.class, Set.of("title"));
        ann = user("ann", "a@x.com");
        User bob = user("bob", "b@x.com");
        user("100%_done", "a@x.com");
        annPost = post(ann, "java");
        post(ann, "java");
        post(bob, "java");
        comment(annPost, "good");
        comment(annPost, "bad");
        em.flush();
        em.clear();
    }

    @Test
    void isEmptyAndIsNotEmptyFilterRows() {
        assertEquals(List.of("100%_done"), names(query.findAll(new ReportCondition().addIsEmpty("posts"), PAGE)));
        assertEquals(List.of("ann", "bob"), names(query.findAll(new ReportCondition().addIsNotEmpty("posts"), PAGE)));
    }

    @Test
    void anOrFilterOnANestedFetchAppliesToTheNestedEntity() {
        JoinReport comments = JoinReport.fetch("comments");
        comments.getFilter().setOrFilter(new ReportFilter().addEqual("content", "good").addEqual("content", "other"));

        Post found = posts.findById(annPost.getId(), comments).orElseThrow();
        assertEquals(1, found.getComments().size());

        JoinReport nested = JoinReport.of("posts");
        JoinReport inner = JoinReport.of("comments");
        inner.getFilter().setOrFilter(new ReportFilter().addEqual("content", "good").addEqual("content", "other"));
        nested.addJoin(inner);
        ReportCondition condition = new ReportCondition().setDistinct(true);
        condition.addJoinReport(nested);
        assertEquals(List.of("ann"), names(query.findAll(condition, PAGE)));
    }

    @Test
    void findOneSeesASecondMatchBehindRepeatedRows() {
        JoinReport join = JoinReport.of("posts", JoinType.INNER);
        join.getFilter().addEqual("title", "java");
        ReportCondition condition = new ReportCondition();
        condition.addJoinReport(join);

        assertThrows(IncorrectResultSizeDataAccessException.class, () -> query.findOne(condition));
        assertEquals("ann", query.findOne(condition.addEqual("username", "ann")).orElseThrow().getUsername());
    }

    @Test
    void severalOrGroupsAreJoinedWithAnd() {
        ReportCondition condition = new ReportCondition()
                .addOrFilter(new ReportFilter().addEqual("username", "ann").addEqual("username", "bob"))
                .addOrFilter(new ReportFilter().addEqual("email", "a@x.com").addEqual("email", "z@x.com"));

        assertEquals(List.of("ann"), names(query.findAll(condition, PAGE)));
    }

    @Test
    void anOrGroupInsideAnOrGroupIsRejected() {
        ReportFilter outer = new ReportFilter().addEqual("username", "ann")
                .setOrFilter(new ReportFilter().addEqual("email", "b@x.com"));

        assertThrows(IllegalArgumentException.class,
                () -> query.findAll(new ReportCondition().setOrFilter(outer), PAGE));
    }

    @Test
    void likeEscapesWildcards() {
        assertEquals(List.of("100%_done"), names(query.findAll(new ReportCondition().addLike("username", "%_"), PAGE)));
    }

    @Test
    void aRequiredConditionRejectsNull() {
        assertThrows(IllegalArgumentException.class, () -> new ReportCondition().addRequiredEqual("email", null));
        assertEquals(3, query.count(new ReportCondition().addEqual("email", null)));
    }

    @Test
    void aPagedReadCannotFetchACollection() {
        ReportCondition condition = new ReportCondition();
        condition.addFetch("posts");

        assertThrows(InvalidDataAccessApiUsageException.class, () -> query.findPage(condition, PAGE));
    }

    @Test
    void aPagedReadCanFetchAToOneAssociation() {
        ReportCondition condition = new ReportCondition();
        condition.addFetch("user");

        Page<Post> page = posts.findPage(condition, PageRequestParam.of(0, 2));
        assertEquals(3, page.getTotalElements());
        assertTrue(page.stream().allMatch(post -> Hibernate.isInitialized(post.getUser())));
    }

    @Test
    void sortingIsLimitedToTheAllowedFields() {
        assertEquals("bob", query.findAll(new ReportCondition(), PageRequestParam.of(0, 10, "username", "desc"))
                .getFirst().getUsername());
        assertThrows(IllegalArgumentException.class,
                () -> query.findAll(new ReportCondition(), PageRequestParam.of(0, 10, "email")));
    }

    @Test
    void scrollContinuesAfterTheLastRow() {
        Sort sort = Sort.by("username");
        Window<User> first = query.scroll(new ReportCondition(), sort, 2, ScrollPosition.keyset());
        Window<User> second = query.scroll(new ReportCondition(), sort, 2, first.positionAt(first.size() - 1));

        assertEquals(List.of("100%_done", "ann"), names(first.getContent()));
        assertEquals(List.of("bob"), names(second.getContent()));
    }

    @Test
    void projectionsSearchAndLock() {
        List<UsernameView> views = query.findAllDto(new ReportCondition().addEqual("username", "ann"), UsernameView.class);
        assertEquals("ann", views.getFirst().getUsername());
        assertEquals(1, query.search(new ReportCondition(), "BOB", List.of("username", "email"), PAGE).getTotalElements());
        assertEquals("ann", query.lockById(ann.getId()).orElseThrow().getUsername());
    }

    interface UsernameView {
        String getUsername();
    }

    private static List<String> names(Collection<User> found) {
        return found.stream().map(User::getUsername).sorted().toList();
    }

    private User user(String username, String email) {
        User user = User.builder().username(username).email(email).build();
        em.persist(user);
        return user;
    }

    private Post post(User user, String title) {
        Post post = Post.builder().title(title).content("text").userId(user.getId()).build();
        em.persist(post);
        return post;
    }

    private void comment(Post post, String content) {
        em.persist(Comment.builder().content(content).postId(post.getId()).userId(post.getUserId()).build());
    }
}
