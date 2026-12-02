package com.codebite.solution.dto;

import com.codebite.solution.entity.ReportStatus;
import com.codebite.solution.entity.ReportTargetType;

import java.time.Instant;

/**
 * One report on the admin Reports page.
 *
 * @param preview           an excerpt of the reported content (the solution's or the comment's text),
 *                          or {@code "(deleted)"} when it is gone
 * @param solutionId        the reported solution, or the solution a reported comment sits on: the
 *                          content's link is {@code /problems/{problemSlug}/solutions/{solutionId}};
 *                          null with {@code problemSlug} when the content is gone
 * @param solutionTitle     that solution's title, null when it is gone
 * @param solutionPublished whether a reported solution is visible (Hide and Unhide flip it); null on
 *                          a comment report or a deleted solution
 */
public record ReportListItem(
        Long id,
        ReportTargetType targetType,
        Long targetId,
        String reporterUsername,
        String reason,
        ReportStatus status,
        String preview,
        Instant createdAt,
        String problemSlug,
        Long solutionId,
        String solutionTitle,
        Boolean solutionPublished
) {
}
