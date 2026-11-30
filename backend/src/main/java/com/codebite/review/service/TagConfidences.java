package com.codebite.review.service;

import com.codebite.review.dto.TagConfidenceItem;
import com.codebite.review.repository.TagConfidenceCount;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A user's Reviews counted by tag and confidence, as {@code ReviewRepository.countConfidenceByTag}
 * returns them, pivoted into one {@link TagConfidenceItem} per tag. The one place a confidence becomes
 * a column: the review stats and the weak-tag recommendations both read it.
 */
public final class TagConfidences {

    private TagConfidences() {
    }

    /** One item per tag from one row per (tag, confidence), tags in the order the rows first name them. */
    public static List<TagConfidenceItem> byTag(List<TagConfidenceCount> rows) {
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
