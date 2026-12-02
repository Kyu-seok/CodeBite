package com.codebite.submission.repository;

import com.codebite.common.exception.ResourceNotFoundException;
import com.codebite.problem.entity.Problem;
import com.codebite.submission.entity.Submission;
import com.codebite.user.entity.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SubmissionRepositoryGetOwnedTest {

    @Mock(answer = Answers.CALLS_REAL_METHODS) private SubmissionRepository submissionRepository;

    private Submission submissionOf(long userId) {
        User owner = new User();
        owner.setId(userId);
        Submission submission = Submission.pending(owner, new Problem(), "java", "code");
        submission.setId(5L);
        return submission;
    }

    @Test
    void theOwnerGetsTheSubmission() {
        Submission submission = submissionOf(1L);
        when(submissionRepository.findById(5L)).thenReturn(Optional.of(submission));

        assertSame(submission, submissionRepository.getOwned(5L, 1L));
    }

    @Test
    void anotherUsersSubmissionIsNotFoundAsAMissingOneIs() {
        when(submissionRepository.findById(5L)).thenReturn(Optional.of(submissionOf(2L)));

        // Don't leak that the submission exists to someone who doesn't own it.
        ResourceNotFoundException e = assertThrows(ResourceNotFoundException.class,
                () -> submissionRepository.getOwned(5L, 1L));
        assertEquals("error.submission.notFound", e.getMessageCode());
        assertArrayEquals(new Object[] {5L}, e.getMessageArgs());
    }

    @Test
    void aMissingSubmissionIsNotFound() {
        when(submissionRepository.findById(5L)).thenReturn(Optional.empty());

        ResourceNotFoundException e = assertThrows(ResourceNotFoundException.class,
                () -> submissionRepository.getOwned(5L, 1L));
        assertEquals("error.submission.notFound", e.getMessageCode());
        assertArrayEquals(new Object[] {5L}, e.getMessageArgs());
    }
}
