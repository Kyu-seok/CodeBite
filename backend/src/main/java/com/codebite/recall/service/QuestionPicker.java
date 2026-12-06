package com.codebite.recall.service;

import com.codebite.recall.entity.RecallAnswer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Which Recall Questions a Recall asks, in what order, and in what order each shows its choices,
 * from the user's earlier answers on the problem: the questions answered wrong in the last Recall
 * come first, then the ones not answered there (never answered, then the longest ago), and the ones
 * answered right there last. Ties are broken from the random source given, so a seeded one makes
 * it repeatable.
 */
public final class QuestionPicker {

    /** How many questions a Recall asks, when the set has that many. */
    public static final int QUESTIONS_PER_RECALL = 4;

    private final Random random;

    public QuestionPicker(Random random) {
        this.random = random;
    }

    /**
     * {@link #QUESTIONS_PER_RECALL} of {@code questionIds} (all of them when fewer), in the order to
     * ask them. {@code earlierAnswers} are the user's answers in earlier Recalls of the problem,
     * finished or not, the latest first. Answers to questions no longer in the set are ignored, and
     * the last Recall is the latest one with an answer to a question still in it.
     */
    public List<String> pick(List<String> questionIds, List<RecallAnswer> earlierAnswers) {
        Set<String> inSet = Set.copyOf(questionIds);
        List<RecallAnswer> answers = earlierAnswers.stream().filter(a -> inSet.contains(a.getQuestionId())).toList();
        Long lastRecallId = answers.isEmpty() ? null : answers.get(0).getRecallId();

        // How recently each question was answered: its first position in the latest-first answers.
        Map<String, Integer> lastSeen = new HashMap<>();
        Map<String, Boolean> rightInLastRecall = new HashMap<>();
        for (int i = 0; i < answers.size(); i++) {
            RecallAnswer answer = answers.get(i);
            lastSeen.putIfAbsent(answer.getQuestionId(), i);
            if (answer.getRecallId().equals(lastRecallId)) {
                rightInLastRecall.put(answer.getQuestionId(), answer.isCorrect());
            }
        }

        List<String> wrongLastTime = new ArrayList<>();
        List<String> notInLastRecall = new ArrayList<>();
        List<String> rightLastTime = new ArrayList<>();
        for (String id : shuffled(questionIds)) {
            Optional<Boolean> right = Optional.ofNullable(rightInLastRecall.get(id));
            if (right.isEmpty()) {
                notInLastRecall.add(id);
            } else if (right.get()) {
                rightLastTime.add(id);
            } else {
                wrongLastTime.add(id);
            }
        }
        // The sort is stable, so questions seen equally long ago stay in their shuffled order.
        notInLastRecall.sort(Comparator.comparingInt((String id) -> lastSeen.getOrDefault(id, Integer.MAX_VALUE))
                .reversed());

        List<String> ordered = new ArrayList<>(wrongLastTime);
        ordered.addAll(notInLastRecall);
        ordered.addAll(rightLastTime);
        return List.copyOf(ordered.subList(0, Math.min(QUESTIONS_PER_RECALL, ordered.size())));
    }

    /** {@code items} in a new random order. */
    public <T> List<T> shuffled(List<T> items) {
        List<T> copy = new ArrayList<>(items);
        Collections.shuffle(copy, random);
        return copy;
    }
}
