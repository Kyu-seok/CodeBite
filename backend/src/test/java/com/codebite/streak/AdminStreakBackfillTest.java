package com.codebite.streak;

import com.codebite.judge.grader.Verdict;
import com.codebite.problem.entity.Difficulty;
import com.codebite.problem.entity.Problem;
import com.codebite.streak.entity.StreakDay;
import com.codebite.streak.repository.StreakDayRepository;
import com.codebite.streak.repository.UserStreakRepository;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.entity.SubmissionStatus;
import com.codebite.user.entity.Role;
import com.codebite.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The V601 backfill gives an admin the Streak Days their Accepted submissions earned while
 * StreakListener still dropped them. Flyway already ran the migration against an empty H2 at
 * context start (proving its syntax); here its statements are re-run over seeded submissions.
 */
@DataJpaTest
@ActiveProfiles("test")
@Sql(statements = {
        "DELETE FROM streak_days",
        "DELETE FROM user_streaks",
        "DELETE FROM submission_results",
        "DELETE FROM submissions",
        "DELETE FROM problems",
        "DELETE FROM users"
}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class AdminStreakBackfillTest {

    private static final String MIGRATION = "db/migration/V601__admin_streak_days.sql";
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 30);

    @Autowired private StreakDayRepository streakDayRepository;
    @Autowired private UserStreakRepository userStreakRepository;
    @Autowired private TestEntityManager entityManager;

    private User admin;
    private User user;
    private Problem problem;

    @BeforeEach
    void setUp() {
        admin = persistUser("backfill-admin", Role.ADMIN);
        user = persistUser("backfill-user", Role.USER);
        problem = new Problem();
        problem.setTitle("backfill-streak");
        problem.setSlug("backfill-streak");
        problem.setDescription("d");
        problem.setDifficulty(Difficulty.EASY);
        problem.setPublished(true);
        problem = entityManager.persist(problem);
        entityManager.flush();
    }

    @Test
    void anAdminEarnsOneDayPerUtcDateWithAnAcceptedSubmission() throws IOException {
        submit(admin, MONDAY, SubmissionStatus.ACCEPTED);
        submit(admin, MONDAY, SubmissionStatus.ACCEPTED);
        submit(admin, MONDAY.plusDays(1), SubmissionStatus.ACCEPTED);
        submit(admin, MONDAY.plusDays(2), SubmissionStatus.WRONG_ANSWER);
        submit(admin, MONDAY.plusDays(3), SubmissionStatus.PENDING);

        runMigration();

        assertEquals(Map.of(MONDAY, false, MONDAY.plusDays(1), false), days(admin));
    }

    @Test
    void aNonAdminSubmissionIsLeftToTheListener() throws IOException {
        submit(user, MONDAY, SubmissionStatus.ACCEPTED);

        runMigration();

        assertEquals(Map.of(), days(user));
    }

    @Test
    void aRepairedDayStaysRepaired() throws IOException {
        streakDayRepository.save(new StreakDay(admin.getId(), MONDAY, true));
        submit(admin, MONDAY, SubmissionStatus.ACCEPTED);

        runMigration();

        assertEquals(Map.of(MONDAY, true), days(admin), "the Repair stays spent");
    }

    @Test
    void handsOutNoRepairProgressAndIsIdempotent() throws IOException {
        submit(admin, MONDAY, SubmissionStatus.ACCEPTED);

        runMigration();
        Map<LocalDate, Boolean> first = days(admin);
        runMigration();

        assertEquals(first, days(admin), "running the backfill again changes nothing");
        assertTrue(userStreakRepository.findAll().isEmpty(), "Repair Progress is not handed out retroactively");
    }

    private void runMigration() throws IOException {
        String sql = new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
        String withoutComments = Arrays.stream(sql.split("\n"))
                .filter(line -> !line.trim().startsWith("--"))
                .collect(Collectors.joining("\n"));
        for (String statement : withoutComments.split(";")) {
            if (!statement.isBlank()) {
                entityManager.getEntityManager().createNativeQuery(statement).executeUpdate();
            }
        }
        entityManager.clear();
    }

    /** The user's Streak Days, each mapped to whether it is a Repaired Day. */
    private Map<LocalDate, Boolean> days(User owner) {
        return streakDayRepository.findByUserIdOrderByStreakDateAsc(owner.getId()).stream()
                .collect(Collectors.toMap(StreakDay::getStreakDate, StreakDay::isRepaired));
    }

    private User persistUser(String name, Role role) {
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@test.com");
        u.setRole(role);
        return entityManager.persist(u);
    }

    /** A submission made at noon UTC on the given day. */
    private void submit(User owner, LocalDate day, SubmissionStatus status) {
        Submission submission = Submission.pending(owner, problem, "python", "x");
        if (status != SubmissionStatus.PENDING) {
            submission.grade(new Verdict(status, List.of(), null, null), List.of());
        }
        submission = entityManager.persistAndFlush(submission);
        // created_at is set by @CreationTimestamp on insert, so backdate it afterwards.
        entityManager.getEntityManager()
                .createQuery("UPDATE Submission s SET s.createdAt = :at WHERE s.id = :id")
                .setParameter("at", day.atTime(12, 0).toInstant(ZoneOffset.UTC))
                .setParameter("id", submission.getId())
                .executeUpdate();
        entityManager.clear();
    }
}
