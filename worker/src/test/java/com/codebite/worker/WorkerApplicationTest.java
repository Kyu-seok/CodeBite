package com.codebite.worker;

import com.codebite.judge.client.JudgeClient;
import com.codebite.judge.dto.JudgeResponse;
import com.codebite.judge.grader.Grader;
import com.codebite.judge.program.ProblemAssets;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.entity.TestCase;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.problem.repository.TestCaseRepository;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.entity.SubmissionStatus;
import com.codebite.submission.event.SubmissionEvent;
import com.codebite.submission.repository.SubmissionRepository;
import com.codebite.user.entity.Role;
import com.codebite.user.entity.User;
import com.codebite.user.repository.UserRepository;
import com.codebite.worker.consumer.SubmissionConsumer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationContext;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

/**
 * The worker's context as it starts in production, on H2 and an in-JVM broker: it grades with the
 * Grader, and never builds ProblemAssets, which only the backend needs.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:worker;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.flyway.enabled=true",
                "app.judge0.url=http://localhost:2358",
                "app.judge0.poll-interval-ms=10"
        })
@EmbeddedKafka(kraft = true, partitions = 1,
        topics = {"submission-events", "submission-events-admin", "submission-results"},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@DirtiesContext
class WorkerApplicationTest {

    private static final byte[] SUBMISSION_EVENT_TYPE = SubmissionEvent.class.getName().getBytes(StandardCharsets.UTF_8);

    @Autowired private ApplicationContext context;
    @Autowired private KafkaListenerEndpointRegistry registry;
    @Autowired private EmbeddedKafkaBroker broker;
    @Autowired private UserRepository userRepository;
    @Autowired private ProblemRepository problemRepository;
    @Autowired private TestCaseRepository testCaseRepository;
    @Autowired private SubmissionRepository submissionRepository;
    @MockBean private JudgeClient judge0;

    @Test
    void startsWithTheGradingBeansAndWithoutProblemAssets() {
        assertThat(context.getBeanNamesForType(SubmissionConsumer.class)).hasSize(1);
        assertThat(context.getBeanNamesForType(Grader.class)).hasSize(1);
        assertThat(context.getBeanNamesForType(ProblemAssets.class)).isEmpty();
    }

    @Test
    void consumesInTheSharedGroupsWhenNoGroupPrefixIsSet() {
        // app.kafka.group-prefix is only for scripts/dev-branch-servers.sh; production's groups stay put.
        assertThat(registry.getListenerContainers()).extracting(MessageListenerContainer::getGroupId)
                .containsExactlyInAnyOrder("codebite-worker", "codebite-worker-admin");
    }

    /**
     * A record that isn't JSON must not wedge its partition: the submission queued behind it is
     * still graded.
     */
    @Test
    void gradesTheSubmissionQueuedBehindAMalformedRecord() throws Exception {
        Problem problem = aProblemWithTestCases();
        answerEveryCaseCorrectly(problem);
        Submission submission = pendingSubmission(problem);

        send("{not json".getBytes(StandardCharsets.UTF_8));
        send(("{\"submissionId\":" + submission.getId() + ",\"sourceCode\":\"print(1)\",\"languageId\":71,"
                + "\"problemId\":" + problem.getId() + ",\"adminSubmission\":false,\"language\":\"python\"}")
                .getBytes(StandardCharsets.UTF_8));

        assertThat(statusOnceGraded(submission)).isEqualTo(SubmissionStatus.ACCEPTED);
    }

    private Problem aProblemWithTestCases() {
        return problemRepository.findAll().stream()
                .filter(p -> !testCaseRepository.findByProblemIdOrderByOrderIndexAsc(p.getId()).isEmpty())
                .findFirst()
                .orElseThrow();
    }

    /** Judge0 stood in: every case's output is the expected one, so a graded submission is ACCEPTED. */
    private void answerEveryCaseCorrectly(Problem problem) {
        List<String> expected = testCaseRepository.findByProblemIdOrderByOrderIndexAsc(problem.getId()).stream()
                .map(TestCase::getExpectedOutput)
                .toList();
        when(judge0.submitBatch(anyList())).thenAnswer(call -> IntStream.range(0, call.<List<?>>getArgument(0).size())
                .mapToObj(i -> new JudgeResponse(String.valueOf(i), null, null, null, null, null, null))
                .toList());
        when(judge0.getBatch(anyList())).thenAnswer(call -> call.<List<String>>getArgument(0).stream()
                .map(token -> new JudgeResponse(token, new JudgeResponse.Status(3, "Accepted"),
                        expected.get(Integer.parseInt(token)), null, null, "0.01", 1024))
                .toList());
    }

    private Submission pendingSubmission(Problem problem) {
        String name = "u" + UUID.randomUUID().toString().substring(0, 8);
        User user = new User();
        user.setUsername(name);
        user.setEmail(name + "@test.com");
        user.setRole(Role.USER);
        return submissionRepository.save(
                Submission.pending(userRepository.save(user), problem, "python", "print(1)"));
    }

    /** Raw bytes with the type header a backend's JsonSerializer sets, in order on one partition. */
    private void send(byte[] value) throws Exception {
        try (Producer<String, byte[]> producer = new DefaultKafkaProducerFactory<>(
                KafkaTestUtils.producerProps(broker), new StringSerializer(), new ByteArraySerializer())
                .createProducer()) {
            ProducerRecord<String, byte[]> record = new ProducerRecord<>("submission-events", value);
            record.headers().add("__TypeId__", SUBMISSION_EVENT_TYPE);
            producer.send(record).get();
        }
    }

    private SubmissionStatus statusOnceGraded(Submission submission) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        SubmissionStatus status = SubmissionStatus.PENDING;
        while (status == SubmissionStatus.PENDING && System.currentTimeMillis() < deadline) {
            Thread.sleep(200);
            status = submissionRepository.findById(submission.getId()).orElseThrow().getStatus();
        }
        return status;
    }
}
