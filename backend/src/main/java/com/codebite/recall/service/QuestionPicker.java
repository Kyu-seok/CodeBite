package com.codebite.recall.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Which Recall Questions a Recall asks, in what order, and in what order each shows its choices:
 * at random for now, from the random source given, so a seeded one makes it repeatable.
 */
public final class QuestionPicker {

    /** How many questions a Recall asks, when the set has that many. */
    public static final int QUESTIONS_PER_RECALL = 4;

    private final Random random;

    public QuestionPicker(Random random) {
        this.random = random;
    }

    /** {@link #QUESTIONS_PER_RECALL} of {@code questionIds} (all of them when fewer), in the order to ask them. */
    public List<String> pick(List<String> questionIds) {
        List<String> shuffled = shuffled(questionIds);
        return List.copyOf(shuffled.subList(0, Math.min(QUESTIONS_PER_RECALL, shuffled.size())));
    }

    /** {@code items} in a new random order. */
    public <T> List<T> shuffled(List<T> items) {
        List<T> copy = new ArrayList<>(items);
        Collections.shuffle(copy, random);
        return copy;
    }
}
