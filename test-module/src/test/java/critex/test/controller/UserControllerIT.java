package critex.test.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import critex.test.dto.request.UserRequest;
import critex.test.entity.Post;
import critex.test.entity.User;
import critex.test.repository.PostRepository;
import critex.test.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
public class UserControllerIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PostRepository postRepository;

    @BeforeEach
    void setUp() {
        postRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void shouldCreateUser() throws Exception {
        UserRequest request = new UserRequest();
        request.setUsername("johndoe");
        request.setEmail("john@example.com");

        mockMvc.perform(post("/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("johndoe"))
                .andExpect(jsonPath("$.email").value("john@example.com"))
                .andExpect(jsonPath("$.id").exists());

        assertEquals(1, userRepository.count());
    }

    @Test
    void shouldGetByUserId() throws Exception {
        User user = User.builder()
                .username("janedoe")
                .email("jane@example.com")
                .build();
        user = userRepository.save(user);

        mockMvc.perform(get("/users/" + user.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("janedoe"))
                .andExpect(jsonPath("$.email").value("jane@example.com"));
    }

    @Test
    void shouldListUsersWithFilter() throws Exception {
        userRepository.save(User.builder().username("user1").email("user1@test.com").build());
        userRepository.save(User.builder().username("user2").email("user2@test.com").build());
        userRepository.save(User.builder().username("other").email("other@test.com").build());

        mockMvc.perform(get("/users")
                .param("username", "user"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].username", containsInAnyOrder("user1", "user2")));
    }

    @Test
    void shouldListEachUserOnceWhenFilteringByPostTitle() throws Exception {
        User writer = userRepository.save(User.builder().username("writer").build());
        userRepository.save(User.builder().username("reader").build());
        postRepository.save(Post.builder().title("java one").userId(writer.getId()).build());
        postRepository.save(Post.builder().title("java two").userId(writer.getId()).build());

        mockMvc.perform(get("/users")
                .param("postTitle", "java"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].username").value("writer"));
    }

    @Test
    void shouldDeleteUser() throws Exception {
        User user = userRepository.save(User.builder().username("deleteMe").build());

        mockMvc.perform(delete("/users/" + user.getId()))
                .andExpect(status().isOk());

        assertEquals(0, userRepository.count());
    }
}
