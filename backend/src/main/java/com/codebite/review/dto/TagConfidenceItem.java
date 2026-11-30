package com.codebite.review.dto;

/** How many of a user's Reviews of problems carrying one tag gave each confidence. */
public record TagConfidenceItem(
        String tagSlug,
        String tagName,
        long again,
        long hard,
        long good,
        long easy
) {
    public long total() {
        return again + hard + good + easy;
    }

    /** The mean confidence with AGAIN as 1 up to EASY as 4; 0 with no Reviews. */
    public double averageConfidence() {
        long total = total();
        return total == 0 ? 0 : (1.0 * again + 2.0 * hard + 3.0 * good + 4.0 * easy) / total;
    }
}
