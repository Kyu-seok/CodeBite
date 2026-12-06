package com.codebite.problem.dto;

import com.codebite.problem.entity.Difficulty;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * {@code tutorial}: this is the Tutorial Problem, which the detail page labels "Tutorial".
 * {@code tags}: the problem's topics, as the list shows them, so the page can place it in the roadmap.
 * {@code hasWalkthrough}: {@code GET /api/problems/{slug}/walkthrough} has one, so the page shows its
 * Walkthrough tab without a request that 404s.
 * {@code hasRecallSet}: the problem has a Recall Set (ADR 0016), so the page can offer a Recall.
 */
public record ProblemDetail(
        Long id,
        Integer problemNumber,
        String title,
        String slug,
        String description,
        Difficulty difficulty,
        Map<String, String> starterCode,
        String constraints,
        boolean published,
        List<TestCaseDto> sampleTestCases,
        Instant createdAt,
        Instant updatedAt,
        boolean tutorial,
        List<TagDto> tags,
        boolean hasWalkthrough,
        boolean hasRecallSet
) {
}
