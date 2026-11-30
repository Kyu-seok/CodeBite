package com.codebite.review.dto;

import com.codebite.review.repository.TagConfidenceCount;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.codebite.review.entity.Confidence.AGAIN;
import static com.codebite.review.entity.Confidence.EASY;
import static com.codebite.review.entity.Confidence.GOOD;
import static com.codebite.review.entity.Confidence.HARD;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TagConfidenceItemTest {

    @Test
    void pivotsOneRowPerTagAndConfidenceIntoOneItemPerTagInFirstSeenOrder() {
        List<TagConfidenceItem> items = TagConfidenceItem.pivot(List.of(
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

    @Test
    void averageRatesAgainOneUpToEasyFour() {
        assertEquals(2.5, new TagConfidenceItem("t", "T", 1, 1, 1, 1).averageConfidence());
        assertEquals(0.0, new TagConfidenceItem("t", "T", 0, 0, 0, 0).averageConfidence());
    }
}
