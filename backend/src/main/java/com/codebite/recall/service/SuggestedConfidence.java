package com.codebite.recall.service;

import com.codebite.review.entity.Confidence;

/**
 * The Confidence a finished Recall suggests: every answer right is Good, one wrong is Hard, two or
 * more wrong is Again. Easy is never suggested: the longest interval is only the user's own claim.
 */
public final class SuggestedConfidence {

    private SuggestedConfidence() {
    }

    public static Confidence forWrongAnswers(int wrong) {
        if (wrong < 0) throw new IllegalArgumentException("wrong answers: " + wrong);
        if (wrong == 0) return Confidence.GOOD;
        if (wrong == 1) return Confidence.HARD;
        return Confidence.AGAIN;
    }
}
