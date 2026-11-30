package com.codebite.review.service;

import com.codebite.review.dto.TagConfidenceItem;
import com.codebite.review.repository.TagConfidenceCount;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.codebite.review.entity.Confidence.AGAIN;
import static com.codebite.review.entity.Confidence.EASY;
import static com.codebite.review.entity.Confidence.GOOD;
import static com.codebite.review.entity.Confidence.HARD;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TagConfidencesTest {

    @Test
    void pivotsOneRowPerTagAndConfidenceIntoOneItemPerTagInFirstSeenOrder() {
        List<TagConfidenceItem> items = TagConfidences.byTag(List.of(
                new TagConfidenceCount("graph", "Graph", HARD, 2),
                new TagConfidenceCount("array", "Array", EASY, 5),
                new TagConfidenceCount("graph", "Graph", AGAIN, 1),
                new TagConfidenceCount("graph", "Graph", GOOD, 3),
                new TagConfidenceCount("graph", "Graph", EASY, 4),
                new TagConfidenceCount("array", "Array", AGAIN, 6)));

        assertEquals(List.of(
                new TagConfidenceItem("graph", "Graph", 1, 2, 3, 4),
                new TagConfidenceItem("array", "Array", 6, 0, 0, 5)), items);
    }
}
