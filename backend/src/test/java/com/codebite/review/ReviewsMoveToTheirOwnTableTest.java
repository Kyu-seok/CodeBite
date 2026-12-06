package com.codebite.review;

import com.codebite.common.time.DayRuns;
import com.codebite.problem.MigratedDatabase;
import com.codebite.review.entity.Confidence;
import com.codebite.review.schedule.Review;
import com.codebite.review.schedule.ReviewSchedule;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * V598 moves Reviews off the submissions table (ADR 0016): a user's ratings on submissions give the
 * same Review Schedules, Due list and Review Streak read from the new table as they did read from
 * the submissions before it ran.
 */
class ReviewsMoveToTheirOwnTableTest {

    private static final String BEFORE = "597";
    private static final Instant NOW = Instant.parse("2026-03-20T12:00:00Z");

    private final MigratedDatabase database = new MigratedDatabase("reviews-move-to-their-own-table");

    @Test
    void ratingsOnSubmissionsKeepTheirSchedulesDueListAndStreak() throws SQLException {
        database.flyway(BEFORE).migrate();
        List<Long> problems = database.query(
                "SELECT id FROM problems ORDER BY id LIMIT 3", row -> row.getLong(1));
        long user = user("reviewer");
        long otherUser = user("someone-else");
        long first = problems.get(0), second = problems.get(1), third = problems.get(2);

        rated(user, first, "GOOD", "2026-03-01T09:00:00Z", "first try");
        rated(user, first, "HARD", "2026-03-03T23:30:00Z", null);
        rated(user, first, "EASY", "2026-03-09T08:00:00Z", null);
        rated(user, second, "AGAIN", "2026-03-04T10:00:00Z", null);
        rated(user, second, "GOOD", "2026-03-05T10:00:00Z", "remembered");
        rated(user, third, "EASY", "2026-03-18T10:00:00Z", null);
        unrated(user, third);
        rated(otherUser, first, "AGAIN", "2026-03-19T10:00:00Z", null);

        Map<Long, ReviewSchedule> schedulesBefore = schedules(user,
                "SELECT problem_id, confidence, reviewed_at FROM submissions "
                        + "WHERE user_id = ? AND confidence IS NOT NULL ORDER BY reviewed_at");
        List<LocalDate> daysBefore = reviewDays(user,
                "SELECT DISTINCT CAST(reviewed_at AS DATE) FROM submissions "
                        + "WHERE user_id = ? AND confidence IS NOT NULL");

        database.migrate();

        Map<Long, ReviewSchedule> schedulesAfter = schedules(user,
                "SELECT problem_id, confidence, reviewed_at FROM reviews "
                        + "WHERE user_id = ? ORDER BY reviewed_at");
        List<LocalDate> daysAfter = reviewDays(user,
                "SELECT DISTINCT CAST(reviewed_at AS DATE) FROM reviews WHERE user_id = ?");

        assertEquals(3, schedulesAfter.size());
        assertEquals(schedulesBefore, schedulesAfter);
        assertEquals(due(schedulesBefore), due(schedulesAfter));
        assertFalse(due(schedulesAfter).isEmpty());
        assertEquals(DayRuns.longest(daysBefore), DayRuns.longest(daysAfter));
        assertEquals(DayRuns.current(daysBefore, LocalDate.of(2026, 3, 19)),
                DayRuns.current(daysAfter, LocalDate.of(2026, 3, 19)));
        assertEquals(List.of("a note without a rating", "first try", "remembered"), database.strings(
                "SELECT notes FROM submissions WHERE user_id = ? AND notes IS NOT NULL ORDER BY notes", user));
        assertEquals(List.of("0"), database.strings( // a submission's note is the only note
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = 'reviews' "
                        + "AND LOWER(COLUMN_NAME) = 'notes'"));
        assertEquals(List.of("1"), database.strings(
                "SELECT COUNT(*) FROM reviews WHERE user_id = ?", otherUser));
    }

    private long user(String name) throws SQLException {
        database.execute("INSERT INTO users (username, email) VALUES (?, ?)", name, name + "@test.com");
        return database.query("SELECT id FROM users WHERE username = ?", row -> row.getLong(1), name).get(0);
    }

    private void rated(long user, long problem, String confidence, String reviewedAt, String notes)
            throws SQLException {
        database.execute("INSERT INTO submissions (user_id, problem_id, language, source_code, status, "
                        + "confidence, reviewed_at, notes) VALUES (?, ?, 'python', 'x', 'ACCEPTED', ?, ?, ?)",
                user, problem, confidence, Timestamp.from(Instant.parse(reviewedAt)), notes);
    }

    private void unrated(long user, long problem) throws SQLException {
        database.execute("INSERT INTO submissions (user_id, problem_id, language, source_code, status, notes) "
                + "VALUES (?, ?, 'python', 'x', 'ACCEPTED', 'a note without a rating')", user, problem);
    }

    private record Rating(long problemId, Review review) {
    }

    /** Each problem's Review Schedule, replayed from the rows {@code sql} returns in rating order. */
    private Map<Long, ReviewSchedule> schedules(long user, String sql) throws SQLException {
        List<Rating> ratings = database.query(sql, row -> new Rating(row.getLong(1), new Review(
                Confidence.valueOf(row.getString(2)), row.getTimestamp(3).toInstant())), user);
        Map<Long, ReviewSchedule> schedules = new TreeMap<>();
        for (Rating rating : ratings) {
            schedules.merge(rating.problemId(), ReviewSchedule.replay(List.of(rating.review())),
                    (earlier, ignored) -> earlier.rate(rating.review().confidence(), rating.review().at()));
        }
        return schedules;
    }

    private List<Long> due(Map<Long, ReviewSchedule> schedules) {
        return schedules.entrySet().stream()
                .filter(entry -> !entry.getValue().nextDueAt().isAfter(NOW))
                .map(Map.Entry::getKey)
                .toList();
    }

    private List<LocalDate> reviewDays(long user, String sql) throws SQLException {
        return database.query(sql, row -> row.getDate(1).toLocalDate(), user);
    }
}
