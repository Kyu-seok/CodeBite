package com.codebite.recall.controller;

import com.codebite.auth.jwt.JwtUserPrincipal;
import com.codebite.recall.dto.FinishRecallRequest;
import com.codebite.recall.dto.RecallAnswerRequest;
import com.codebite.recall.dto.RecallAnswerResponse;
import com.codebite.recall.dto.RecallAvailability;
import com.codebite.recall.dto.RecallPreviewAnswerRequest;
import com.codebite.recall.dto.RecallResponse;
import com.codebite.recall.service.RecallService;
import com.codebite.review.dto.ReviewStateResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Recalls on a problem, under its Slug (or a Former Slug): whether the user can start one, start,
 * answer, finish, and an ADMIN's preview answers. JWT required.
 */
@RestController
@RequestMapping("/api/problems/{slug}/recalls")
public class RecallController {

    private final RecallService recallService;

    public RecallController(RecallService recallService) {
        this.recallService = recallService;
    }

    /** Whether a start would succeed: a Recall Set, and the problem Solved or the user an ADMIN (a preview). */
    @GetMapping("/available")
    public ResponseEntity<RecallAvailability> available(
            @PathVariable String slug,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        return ResponseEntity.ok(new RecallAvailability(recallService.canRecall(slug, principal.id())));
    }

    @PostMapping
    public ResponseEntity<RecallResponse> start(
            @PathVariable String slug,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        return ResponseEntity.ok(recallService.start(slug, principal.id()));
    }

    @PostMapping("/{recallId}/answers")
    public ResponseEntity<RecallAnswerResponse> answer(
            @PathVariable String slug,
            @PathVariable Long recallId,
            @Valid @RequestBody RecallAnswerRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        return ResponseEntity.ok(recallService.answer(
                slug, principal.id(), recallId, request.questionId(), request.choiceId()));
    }

    /** An answer in an ADMIN's preview (a started Recall with {@code preview} set): feedback only, nothing stored. */
    @PostMapping("/preview/answers")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<RecallAnswerResponse> previewAnswer(
            @PathVariable String slug,
            @Valid @RequestBody RecallPreviewAnswerRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        return ResponseEntity.ok(recallService.previewAnswer(slug, principal.id(), request));
    }

    /** Confirms the Confidence, making the Recall's one Review; returns the problem's new Review Schedule snapshot. */
    @PostMapping("/{recallId}/finish")
    public ResponseEntity<ReviewStateResponse> finish(
            @PathVariable String slug,
            @PathVariable Long recallId,
            @Valid @RequestBody FinishRecallRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        return ResponseEntity.ok(recallService.finish(slug, principal.id(), recallId, request.confidence()));
    }
}
