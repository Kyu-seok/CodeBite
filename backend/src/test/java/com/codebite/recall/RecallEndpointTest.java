package com.codebite.recall;

import com.codebite.auth.jwt.JwtTokenProvider;
import com.codebite.judge.grader.CaseVerdict;
import com.codebite.judge.grader.Verdict;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.problem.repository.TestCaseRepository;
import com.codebite.problem.service.RecallSets;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.entity.SubmissionStatus;
import com.codebite.submission.repository.SubmissionRepository;
import com.codebite.user.entity.Role;
import com.codebite.user.entity.User;
import com.codebite.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The Recall endpoints need a JWT, and a start shows the questions without saying which choice is right. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class RecallEndpointTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired ProblemRepository problemRepository;
    @Autowired TestCaseRepository testCaseRepository;
    @Autowired SubmissionRepository submissionRepository;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired RecallSets recallSets;

    @Test
    void startingARecallNeedsAJwt() throws Exception {
        mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aStartedRecallAsksFourQuestionsWithoutGivingAwayTheAnswers() throws Exception {
        String token = solvedPilotUserToken();

        mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recallId").isNumber())
                .andExpect(jsonPath("$.language").value("java"))
                .andExpect(jsonPath("$.questions.length()").value(4))
                .andExpect(jsonPath("$.questions[0].prompt.en").isString())
                .andExpect(jsonPath("$.questions[0].choices[0].id").isString())
                .andExpect(jsonPath("$.questions[0].choices[0].right").doesNotExist())
                .andExpect(jsonPath("$.questions[0].choices[0].explanation").doesNotExist());
    }

    @Test
    void noResponseBeforeAnAnswerNamesTheSetsChoiceIds_andTheIdsItGivesAreAnswerable() throws Exception {
        String token = solvedPilotUserToken();
        String started = mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        Number recallId = JsonPath.read(started, "$.recallId");
        String questionId = JsonPath.read(started, "$.questions[0].id");
        List<String> shown = JsonPath.read(started, "$.questions[0].choices[*].id");

        assertThat(JsonPath.<List<String>>read(started, "$.questions[*].choices[*].id"))
                .doesNotContainAnyElementsOf(pilotChoiceIds());
        String feedback = mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls/" + recallId + "/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":\"" + questionId + "\",\"choiceId\":\"" + shown.get(0) + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(shown).contains(JsonPath.<String>read(feedback, "$.rightChoiceId"));
    }

    @Test
    void aPreviewNamesNoneOfTheSetsChoiceIdsEither() throws Exception {
        User admin = new User();
        admin.setUsername("recall-endpoint-admin");
        admin.setEmail("recall-endpoint-admin@test.com");
        admin.setRole(Role.ADMIN);
        String token = jwtTokenProvider.generateToken(userRepository.save(admin));
        String started = mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        String questionId = JsonPath.read(started, "$.questions[0].id");
        List<String> shown = JsonPath.read(started, "$.questions[0].choices[*].id");

        assertThat(JsonPath.<List<String>>read(started, "$.questions[*].choices[*].id"))
                .doesNotContainAnyElementsOf(pilotChoiceIds());
        String feedback = mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls/preview/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionIds\":[\"" + questionId + "\"],\"answers\":[{\"questionId\":\""
                                + questionId + "\",\"choiceId\":\"" + shown.get(0) + "\"}]}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(shown).contains(JsonPath.<String>read(feedback, "$.rightChoiceId"));
    }

    @Test
    void theBackendSaysWhetherTheSignedInUserCanRecall() throws Exception {
        mockMvc.perform(get("/api/problems/snack-drawer-pair/recalls/available")
                        .header("Authorization", "Bearer " + solvedPilotUserToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canRecall").value(true));
        mockMvc.perform(get("/api/problems/snack-drawer-pair/recalls/available"))
                .andExpect(status().isUnauthorized());
    }

    private List<String> pilotChoiceIds() {
        return recallSets.set("snack-drawer-pair").orElseThrow().questions().stream()
                .flatMap(q -> q.choices().stream()).map(c -> c.id()).toList();
    }

    @Test
    void anAnswerToAQuestionTheRecallDoesNotAskIsABadRequest() throws Exception {
        String token = solvedPilotUserToken();
        String started = mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        Number recallId = JsonPath.read(started, "$.recallId");

        mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls/" + recallId + "/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":\"no-such-question\",\"choiceId\":\"a\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aPreviewAnswerIsForbiddenToAUser() throws Exception {
        mockMvc.perform(post("/api/problems/snack-drawer-pair/recalls/preview/answers")
                        .header("Authorization", "Bearer " + solvedPilotUserToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionIds\":[\"q\"],\"answers\":[{\"questionId\":\"q\",\"choiceId\":\"a\"}]}"))
                .andExpect(status().isForbidden());
    }

    private String solvedPilotUserToken() {
        User user = new User();
        user.setUsername("recall-endpoint");
        user.setEmail("recall-endpoint@test.com");
        user.setRole(Role.USER);
        user = userRepository.save(user);
        Problem pilot = problemRepository.findBySlugOrFormerSlug("snack-drawer-pair").orElseThrow();
        Submission accepted = Submission.pending(user, pilot, "java", "code");
        accepted.grade(Verdict.of(List.of(new CaseVerdict(SubmissionStatus.ACCEPTED, true, "", null, null, 1, 1))),
                List.of(testCaseRepository.findByProblemIdOrderByOrderIndexAsc(pilot.getId()).get(0)));
        submissionRepository.save(accepted);
        return jwtTokenProvider.generateToken(user);
    }
}
