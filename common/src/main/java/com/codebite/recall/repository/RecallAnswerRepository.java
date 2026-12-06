package com.codebite.recall.repository;

import com.codebite.recall.entity.RecallAnswer;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface RecallAnswerRepository extends Repository<RecallAnswer, Long> {

    RecallAnswer save(RecallAnswer answer);

    /** One Recall's answers, in the order given. */
    List<RecallAnswer> findByRecallIdOrderByIdAsc(Long recallId);

    /** Every answer the user gave in Recalls of the problem, finished or not, the latest first. */
    @Query("SELECT a FROM RecallAnswer a, Recall r WHERE a.recallId = r.id"
            + " AND r.userId = :userId AND r.problemId = :problemId ORDER BY a.id DESC")
    List<RecallAnswer> findByUserIdAndProblemIdLatestFirst(@Param("userId") Long userId,
                                                           @Param("problemId") Long problemId);
}
