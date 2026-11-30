package com.codebite.submission.service;

import com.codebite.common.exception.ResourceNotFoundException;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.repository.SubmissionRepository;

/** The one check that a submission belongs to the user acting on it. */
public final class OwnedSubmissions {

    private OwnedSubmissions() {
    }

    /**
     * The submission with this id when {@code userId} owns it. Another user's submission is not found,
     * exactly as a missing one is, so its existence doesn't leak.
     */
    public static Submission find(SubmissionRepository submissions, Long id, Long userId) {
        Submission submission = submissions.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("error.submission.notFound", id));
        if (!submission.getUser().getId().equals(userId)) {
            throw new ResourceNotFoundException("error.submission.notFound", id);
        }
        return submission;
    }
}
