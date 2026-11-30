package com.codebite.review.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TagConfidenceItemTest {

    @Test
    void averageRatesAgainOneUpToEasyFour() {
        assertEquals(2.5, new TagConfidenceItem("t", "T", 1, 1, 1, 1).averageConfidence());
        assertEquals(0.0, new TagConfidenceItem("t", "T", 0, 0, 0, 0).averageConfidence());
    }
}
