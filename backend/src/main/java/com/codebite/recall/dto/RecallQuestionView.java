package com.codebite.recall.dto;

import com.codebite.problem.service.RecallSet;

import java.util.List;
import java.util.Map;

/**
 * A Recall Question as the page shows it before it is answered: {@code prompt} by locale
 * ({@code en}, {@code ko}), and choices without which one is right or why.
 */
public record RecallQuestionView(String id, String kind, Map<String, String> prompt, List<Choice> choices) {

    /** A choice's {@code text} by locale, or its {@code code}: a snippet per Language code. */
    public record Choice(String id, Map<String, String> text, Map<String, RecallSet.Snippet> code) {
    }

    public static RecallQuestionView of(RecallSet.Question question, List<RecallSet.Choice> choicesInOrder) {
        return new RecallQuestionView(question.id(), question.kind(), question.prompt(),
                choicesInOrder.stream().map(c -> new Choice(c.id(), c.text(), c.code())).toList());
    }
}
