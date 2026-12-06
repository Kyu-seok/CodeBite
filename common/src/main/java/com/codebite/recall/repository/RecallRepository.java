package com.codebite.recall.repository;

import com.codebite.recall.entity.Recall;
import org.springframework.data.repository.Repository;

import java.util.Optional;

public interface RecallRepository extends Repository<Recall, Long> {

    Recall save(Recall recall);

    Optional<Recall> findById(Long id);

    long countByUserId(Long userId);
}
