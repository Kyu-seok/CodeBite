package com.codebite.recall.repository;

import com.codebite.recall.entity.RecallAnswer;
import org.springframework.data.repository.Repository;

import java.util.List;

public interface RecallAnswerRepository extends Repository<RecallAnswer, Long> {

    RecallAnswer save(RecallAnswer answer);

    /** One Recall's answers, in the order given. */
    List<RecallAnswer> findByRecallIdOrderByIdAsc(Long recallId);
}
