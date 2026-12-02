package com.codebite.solution;

import com.codebite.common.exception.UnsupportedValueException;
import com.codebite.solution.dto.CreateSolutionRequest;
import com.codebite.solution.dto.SolutionDetail;
import com.codebite.solution.service.SolutionService;
import com.codebite.user.entity.Role;
import com.codebite.user.entity.User;
import com.codebite.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.containsInAnyOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/problems/{slug}/solutions} resolves its slug as every other slug lookup does, so a
 * Former Slug lists the problem's solutions; a solution's languages are checked as every other
 * language code is; and the language filter matches any case of a code, in the request and in
 * stored rows.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SolutionListEndpointTest {

    private static final String CONTENT = "A solution body long enough to pass the fifty character minimum.";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository userRepository;
    @Autowired private SolutionService solutionService;

    private Long authorId;

    @BeforeEach
    void setUp() {
        User author = new User();
        author.setUsername("solution-author");
        author.setEmail("solution-author@test.com");
        author.setRole(Role.USER);
        authorId = userRepository.save(author).getId();
    }

    @Test
    void aFormerSlugListsTheProblemsSolutions() throws Exception {
        solutionService.create("rotting-donuts",
                new CreateSolutionRequest("BFS from every rotten cell", CONTENT, Set.of("python"), null, null),
                authorId);
        jdbc.update("INSERT INTO problem_former_slugs (slug, problem_id) "
                + "SELECT 'rotting-oranges-old', id FROM problems WHERE slug = 'rotting-donuts'");

        mockMvc.perform(get("/api/problems/rotting-donuts/solutions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/problems/rotting-oranges-old/solutions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].title").value("BFS from every rotten cell"));
    }

    @Test
    void anUnknownSlugIs404() throws Exception {
        mockMvc.perform(get("/api/problems/nonexistent/solutions"))
                .andExpect(status().isNotFound());
    }

    @Test
    void aMixedCaseLanguageIsAcceptedAndStoredAsItsCode() {
        SolutionDetail created = solutionService.create("rotting-donuts",
                new CreateSolutionRequest("Mixed case language", CONTENT, Set.of("Python"), null, null),
                authorId);

        assertEquals(List.of("python"), created.languages());
    }

    @Test
    void theLanguageFilterMatchesAnyCaseOfTheCode() throws Exception {
        Long created = solutionService.create("rotting-donuts",
                new CreateSolutionRequest("Python solution", CONTENT, Set.of("python"), null, null),
                authorId).id();
        solutionService.create("rotting-donuts",
                new CreateSolutionRequest("Java solution", CONTENT, Set.of("java"), null, null),
                authorId);
        // A row stored before codes were lower-cased on the way in.
        Long older = solutionService.create("rotting-donuts",
                new CreateSolutionRequest("Older mixed-case row", CONTENT, Set.of("python"), null, null),
                authorId).id();
        jdbc.update("UPDATE solution_languages SET language = 'Python' WHERE solution_id = ?", older);

        for (String filter : List.of("python", "Python", "PYTHON")) {
            mockMvc.perform(get("/api/problems/rotting-donuts/solutions").param("language", filter))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.content[*].id").value(
                            containsInAnyOrder(created.intValue(), older.intValue())));
        }
    }

    @Test
    void anUnsupportedLanguageIsRejected() {
        assertThrows(UnsupportedValueException.class, () -> solutionService.create("rotting-donuts",
                new CreateSolutionRequest("Unsupported language", CONTENT, Set.of("c"), null, null),
                authorId));
    }
}
