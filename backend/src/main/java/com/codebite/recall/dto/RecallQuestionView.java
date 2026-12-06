package com.codebite.recall.dto;

import com.codebite.problem.service.RecallSet;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A Recall Question as the page shows it before it is answered: {@code prompt} by locale
 * ({@code en}, {@code ko}), and choices without which one is right or why. A choice's {@code id}
 * is the opaque token the page answers with, never the Recall Set's own choice id.
 */
public record RecallQuestionView(String id, String kind, Map<String, String> prompt, List<Choice> choices) {

    /** A choice's {@code text} by locale, or its {@code code}: a snippet per Language code. */
    public record Choice(String id, Map<String, String> text, Map<String, RecallSet.Snippet> code) {
    }

    public static RecallQuestionView of(RecallSet.Question question, List<RecallSet.Choice> choicesInOrder,
                                        Function<RecallSet.Choice, String> tokenOf) {
        return new RecallQuestionView(question.id(), question.kind(), question.prompt(),
                choicesInOrder.stream().map(c -> new Choice(tokenOf.apply(c), c.text(), c.code())).toList());
    }
}
