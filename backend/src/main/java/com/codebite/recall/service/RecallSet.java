package com.codebite.recall.service;

import com.codebite.problem.service.RecallSets;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One problem's Recall Set (GLOSSARY.md) as the Recall reads it: the file {@link RecallSets} loads,
 * whose shape {@code RecallSetsAreWellFormedTest} holds every committed set to.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RecallSet(List<Question> questions) {

    private static final ObjectMapper JSON = new ObjectMapper();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Question(String id, String kind, Map<String, String> prompt, List<Choice> choices) {

        public Optional<Choice> choice(String choiceId) {
            return choices.stream().filter(c -> c.id().equals(choiceId)).findFirst();
        }

        public Choice rightChoice() {
            return choices.stream().filter(Choice::right).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Recall Question without a right choice: " + id));
        }
    }

    /** A choice is either {@code text} (by locale) or {@code code} (a snippet per Language code). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Choice(String id, boolean right, Map<String, String> text, Map<String, Snippet> code,
                         Map<String, String> explanation) {
    }

    /** A complete {@code Solution} class, and the 1-based inclusive line range of it the page shows. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Snippet(String source, List<Integer> lines) {
    }

    public static RecallSet from(JsonNode json) {
        try {
            return JSON.treeToValue(json, RecallSet.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Recall Set does not have the expected shape: " + e.getOriginalMessage(), e);
        }
    }

    public Optional<Question> question(String questionId) {
        return questions.stream().filter(q -> q.id().equals(questionId)).findFirst();
    }

    public List<String> questionIds() {
        return questions.stream().map(Question::id).toList();
    }
}
