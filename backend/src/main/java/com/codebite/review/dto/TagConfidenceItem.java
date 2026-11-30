package com.codebite.review.dto;

import com.codebite.review.repository.TagConfidenceCount;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    /** One item per tag from one row per (tag, confidence), tags in the order the rows first name them. */
    public static List<TagConfidenceItem> pivot(List<TagConfidenceCount> rows) {
        record TagKey(String slug, String name) {}
        Map<TagKey, long[]> byTag = new LinkedHashMap<>();
        for (TagConfidenceCount row : rows) {
            long[] counts = byTag.computeIfAbsent(new TagKey(row.slug(), row.name()), k -> new long[4]);
            int index = switch (row.confidence()) {
                case AGAIN -> 0;
                case HARD -> 1;
                case GOOD -> 2;
                case EASY -> 3;
            };
            counts[index] += row.count();
        }
        List<TagConfidenceItem> items = new ArrayList<>();
        byTag.forEach((tag, c) -> items.add(new TagConfidenceItem(tag.slug(), tag.name(), c[0], c[1], c[2], c[3])));
        return items;
    }
}
