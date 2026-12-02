package com.codebite.solution;

import com.codebite.auth.jwt.JwtTokenProvider;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.solution.entity.ContentReport;
import com.codebite.solution.entity.ReportStatus;
import com.codebite.solution.entity.ReportTargetType;
import com.codebite.solution.entity.Solution;
import com.codebite.solution.entity.SolutionComment;
import com.codebite.solution.repository.ContentReportRepository;
import com.codebite.solution.repository.SolutionCommentRepository;
import com.codebite.solution.repository.SolutionRepository;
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
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The admin Reports endpoints of {@code AdminSolutionController}, as the Reports page calls them. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminReportsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenProvider jwtTokenProvider;
    @Autowired private UserRepository userRepository;
    @Autowired private ProblemRepository problemRepository;
    @Autowired private SolutionRepository solutionRepository;
    @Autowired private SolutionCommentRepository commentRepository;
    @Autowired private ContentReportRepository reportRepository;

    private String adminToken;
    private String userToken;
    private User reporter;
    private Solution solution;
    private SolutionComment comment;

    @BeforeEach
    void setUp() {
        User admin = saveUser("reportadmin", Role.ADMIN);
        adminToken = jwtTokenProvider.generateToken(admin);
        reporter = saveUser("reportfiler", Role.USER);
        userToken = jwtTokenProvider.generateToken(reporter);
        User author = saveUser("reportedauthor", Role.USER);

        Problem problem = problemRepository.findBySlug("snack-drawer-pair").orElseThrow();
        solution = new Solution();
        solution.setProblem(problem);
        solution.setAuthor(author);
        solution.setTitle("Two pointers after sorting");
        solution.setContent("Sort the drawer, then walk two pointers inward until they meet.");
        solution = solutionRepository.save(solution);

        comment = new SolutionComment();
        comment.setSolution(solution);
        comment.setAuthor(author);
        comment.setContent("This is spam, buy my course");
        comment = commentRepository.save(comment);
    }

    @Test
    void list_showsASolutionReportWithItsExcerptReasonReporterAndLink() throws Exception {
        ContentReport report = file(ReportTargetType.SOLUTION, solution.getId(), "Copied from an editorial");

        mockMvc.perform(get("/api/admin/reports?type=SOLUTION")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(report.getId()))
                .andExpect(jsonPath("$.content[0].targetType").value("SOLUTION"))
                .andExpect(jsonPath("$.content[0].reason").value("Copied from an editorial"))
                .andExpect(jsonPath("$.content[0].reporterUsername").value("reportfiler"))
                .andExpect(jsonPath("$.content[0].status").value("OPEN"))
                .andExpect(jsonPath("$.content[0].preview")
                        .value("Sort the drawer, then walk two pointers inward until they meet."))
                .andExpect(jsonPath("$.content[0].solutionTitle").value("Two pointers after sorting"))
                .andExpect(jsonPath("$.content[0].solutionId").value(solution.getId()))
                .andExpect(jsonPath("$.content[0].problemSlug").value("snack-drawer-pair"))
                .andExpect(jsonPath("$.content[0].solutionPublished").value(true));
    }

    @Test
    void list_linksACommentReportToTheSolutionTheCommentSitsOn() throws Exception {
        file(ReportTargetType.COMMENT, comment.getId(), "Spam");
        file(ReportTargetType.SOLUTION, solution.getId(), "Wrong");

        mockMvc.perform(get("/api/admin/reports?type=COMMENT")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].targetType").value("COMMENT"))
                .andExpect(jsonPath("$.content[0].preview").value("This is spam, buy my course"))
                .andExpect(jsonPath("$.content[0].solutionId").value(solution.getId()))
                .andExpect(jsonPath("$.content[0].problemSlug").value("snack-drawer-pair"))
                .andExpect(jsonPath("$.content[0].solutionPublished").doesNotExist());
    }

    @Test
    void list_filtersByStatus() throws Exception {
        ContentReport open = file(ReportTargetType.SOLUTION, solution.getId(), "Still open");
        ContentReport resolved = file(ReportTargetType.COMMENT, comment.getId(), "Handled");
        resolved.setStatus(ReportStatus.RESOLVED);

        mockMvc.perform(get("/api/admin/reports?status=RESOLVED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(resolved.getId()));
        mockMvc.perform(get("/api/admin/reports")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(open.getId()));
    }

    @Test
    void list_showsADeletedTargetAsDeletedWithNoLink() throws Exception {
        file(ReportTargetType.SOLUTION, 987654L, "Gone");

        mockMvc.perform(get("/api/admin/reports")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].preview").value("(deleted)"))
                .andExpect(jsonPath("$.content[0].problemSlug").doesNotExist())
                .andExpect(jsonPath("$.content[0].solutionId").doesNotExist());
    }

    @Test
    void resolve_closesTheReportAndLeavesTheCommentInPlace() throws Exception {
        ContentReport report = file(ReportTargetType.COMMENT, comment.getId(), "Spam");

        mockMvc.perform(post("/api/admin/reports/" + report.getId() + "/resolve")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"RESOLVE\"}"))
                .andExpect(status().isNoContent());

        assertEquals(ReportStatus.RESOLVED, reportRepository.findById(report.getId()).orElseThrow().getStatus());
        assertTrue(commentRepository.findById(comment.getId()).isPresent());
    }

    @Test
    void resolve_closesTheReportAndLeavesTheSolutionVisible() throws Exception {
        ContentReport report = file(ReportTargetType.SOLUTION, solution.getId(), "Wrong");

        mockMvc.perform(post("/api/admin/reports/" + report.getId() + "/resolve")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"RESOLVE\"}"))
                .andExpect(status().isNoContent());

        assertEquals(ReportStatus.RESOLVED, reportRepository.findById(report.getId()).orElseThrow().getStatus());
        assertTrue(solutionRepository.findById(solution.getId()).orElseThrow().isPublished());
    }

    @Test
    void hideThenUnhide_flipsWhetherTheSolutionIsPublished() throws Exception {
        mockMvc.perform(post("/api/admin/solutions/" + solution.getId() + "/hide")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        assertFalse(solutionRepository.findById(solution.getId()).orElseThrow().isPublished());

        mockMvc.perform(post("/api/admin/solutions/" + solution.getId() + "/unhide")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        assertTrue(solutionRepository.findById(solution.getId()).orElseThrow().isPublished());
    }

    @Test
    void hide_ofAMissingSolution_isNotFound() throws Exception {
        mockMvc.perform(post("/api/admin/solutions/987654/hide")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void aNonAdmin_isForbiddenFromEveryReportsEndpoint() throws Exception {
        ContentReport report = file(ReportTargetType.SOLUTION, solution.getId(), "Wrong");
        String bearer = "Bearer " + userToken;

        mockMvc.perform(get("/api/admin/reports").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/reports/" + report.getId() + "/resolve")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"RESOLVE\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/solutions/" + solution.getId() + "/hide").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/solutions/" + solution.getId() + "/unhide").header("Authorization", bearer))
                .andExpect(status().isForbidden());

        assertEquals(ReportStatus.OPEN, reportRepository.findById(report.getId()).orElseThrow().getStatus());
        assertTrue(solutionRepository.findById(solution.getId()).orElseThrow().isPublished());
    }

    private ContentReport file(ReportTargetType type, Long targetId, String reason) {
        ContentReport report = new ContentReport();
        report.setTargetType(type);
        report.setTargetId(targetId);
        report.setReporter(reporter);
        report.setReason(reason);
        report.setStatus(ReportStatus.OPEN);
        return reportRepository.save(report);
    }

    private User saveUser(String username, Role role) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "@test.com");
        user.setRole(role);
        return userRepository.save(user);
    }
}
