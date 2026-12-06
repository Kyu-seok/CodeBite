package com.codebite.recall.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** One answer in a Recall: the choice picked for one Recall Question, and whether it was the right one. */
@Entity
@Table(name = "recall_answers")
public class RecallAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recall_id", nullable = false)
    private Long recallId;

    @Column(name = "question_id", nullable = false, length = 100)
    private String questionId;

    @Column(name = "choice_id", nullable = false, length = 100)
    private String choiceId;

    @Column(name = "correct", nullable = false)
    private boolean correct;

    @Column(name = "answered_at", nullable = false)
    private Instant answeredAt;

    protected RecallAnswer() {
    }

    public static RecallAnswer of(Long recallId, String questionId, String choiceId, boolean correct, Instant at) {
        RecallAnswer answer = new RecallAnswer();
        answer.recallId = recallId;
        answer.questionId = questionId;
        answer.choiceId = choiceId;
        answer.correct = correct;
        answer.answeredAt = at;
        return answer;
    }

    public Long getId() {
        return id;
    }

    public Long getRecallId() {
        return recallId;
    }

    public String getQuestionId() {
        return questionId;
    }

    public String getChoiceId() {
        return choiceId;
    }

    public boolean isCorrect() {
        return correct;
    }

    public Instant getAnsweredAt() {
        return answeredAt;
    }
}
