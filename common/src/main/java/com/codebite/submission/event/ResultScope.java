package com.codebite.submission.event;

import com.codebite.submission.entity.SubmissionStatus;

import java.util.function.Predicate;

/**
 * Which Verdicts on {@code submission-results} a listener acts on.
 *
 * <p>Each listener names its scope once, at the top of its handler, so the rule that decides
 * whether an event matters to it is read in one place and written in one. Admin submissions are
 * the recurring question. What a listener writes for one user alone (a Streak Day, a Solution
 * Commit) counts an admin's submissions like anyone's; a figure other users see or compare against
 * leaves them out, since admin bulk validation would swamp it.
 */
public enum ResultScope implements Predicate<SubmissionResultEvent> {

    /**
     * Every Accepted Verdict, admins' included. Streak Days: a Streak is its owner's alone and no
     * one else compares against it, so an admin solving problems keeps one like anyone. Solution
     * Commits: the GitHub Link is the opt-in, so an admin account with no link commits nothing.
     */
    ACCEPTED_ALL,

    /**
     * Every Verdict of non-admin submissions. Stats: the site figures and the leaderboard, which
     * admin bulk validation would inflate on every problem it runs.
     */
    USERS,

    /** Every Verdict. The SSE push. */
    ALL;

    @Override
    public boolean test(SubmissionResultEvent event) {
        return switch (this) {
            case ACCEPTED_ALL -> event.status() == SubmissionStatus.ACCEPTED;
            case USERS -> !event.adminSubmission();
            case ALL -> true;
        };
    }
}
