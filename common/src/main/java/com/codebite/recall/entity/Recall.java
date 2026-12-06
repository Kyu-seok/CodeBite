package com.codebite.recall.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * A Recall (GLOSSARY.md, ADR 0016) as stored: who started it on which problem, when, and the
 * Recall Question ids picked, in the order they are asked. It is finished when a Confidence is
 * confirmed, which makes its one Review; an unfinished Recall makes none.
 */
@Entity
@Table(name = "recalls")
public class Recall {

    private static final String SEPARATOR = ",";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "problem_id", nullable = false)
    private Long problemId;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "question_ids", nullable = false, length = 1000)
    private String questionIds;

    protected Recall() {
    }

    public static Recall start(Long userId, Long problemId, List<String> questionIds, Instant at) {
        Recall recall = new Recall();
        recall.userId = userId;
        recall.problemId = problemId;
        recall.questionIds = String.join(SEPARATOR, questionIds);
        recall.startedAt = at;
        return recall;
    }

    public void finish(Instant at) {
        this.finishedAt = at;
    }

    public boolean isFinished() {
        return finishedAt != null;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getProblemId() {
        return problemId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    /** The Recall Question ids asked, in order. */
    public List<String> getQuestionIds() {
        return Arrays.asList(questionIds.split(SEPARATOR));
    }
}
