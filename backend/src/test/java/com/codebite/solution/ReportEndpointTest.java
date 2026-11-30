package com.codebite.solution;

import com.codebite.auth.jwt.JwtTokenProvider;
import com.codebite.solution.dto.CreateSolutionRequest;
import com.codebite.solution.service.SolutionService;
import com.codebite.user.entity.Role;
import com.codebite.user.entity.User;
import com.codebite.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code POST /api/solutions/{id}/report}: one report per user and target, and an error message names
 * the id as written, without digit grouping.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ReportEndpointTest {

    private static final String CONTENT = "A solution body long enough to pass the fifty character minimum.";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SolutionService solutionService;
    @Autowired private JwtTokenProvider jwtTokenProvider;

    private Long solutionId;
    private String reporterToken;

    @BeforeEach
    void setUp() {
        Long authorId = userRepository.save(user("report-author")).getId();
        solutionId = solutionService.create("rotting-donuts",
                new CreateSolutionRequest("A solution to report", CONTENT, Set.of("python"), null, null),
                authorId).id();
        reporterToken = jwtTokenProvider.generateToken(userRepository.save(user("reporter")));
    }

    @Test
    void aSecondReportOfTheSameSolutionIs409() throws Exception {
        report(solutionId, "en").andExpect(status().isCreated());

        report(solutionId, "en")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("You have already reported this content"));
        report(solutionId, "ko")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 신고한 콘텐츠입니다"));
    }

    @Test
    void anotherUserMayReportTheSameSolution() throws Exception {
        report(solutionId, "en").andExpect(status().isCreated());
        reporterToken = jwtTokenProvider.generateToken(userRepository.save(user("second-reporter")));

        report(solutionId, "en").andExpect(status().isCreated());
    }

    @Test
    void aNotFoundMessagePrintsTheIdWithoutGrouping() throws Exception {
        report(1234L, "en")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Solution not found: 1234"));
        report(1234L, "ko")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("풀이를 찾을 수 없습니다: 1234"));
    }

    private ResultActions report(Long id, String language) throws Exception {
        return mockMvc.perform(post("/api/solutions/" + id + "/report")
                .header("Authorization", "Bearer " + reporterToken)
                .header("Accept-Language", language)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"spam\"}"));
    }

    private static User user(String username) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "@test.com");
        user.setRole(Role.USER);
        return user;
    }
}
