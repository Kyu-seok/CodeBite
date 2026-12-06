package com.codebite.problem;

import com.codebite.problem.service.RecallSets;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Recall Set files as the backend reads them once at startup (ADR 0016). */
class RecallSetsTest {

    @Test
    void aSlugWithAFileHasItsRecallSet() {
        RecallSets recallSets = new RecallSets("classpath:recall-set-fixtures/valid/");

        assertThat(recallSets.has("pair-sum")).isTrue();
        assertThat(recallSets.of("pair-sum").orElseThrow().path("questions").isArray()).isTrue();
        assertThat(recallSets.slugs()).containsExactly("pair-sum");
    }

    @Test
    void aSlugWithoutAFileHasNone() {
        RecallSets recallSets = new RecallSets("classpath:recall-set-fixtures/valid/");

        assertThat(recallSets.has("two-sum")).isFalse();
        assertThat(recallSets.of("two-sum")).isEmpty();
    }

    @Test
    void aFileThatDoesNotParseFailsStartup() {
        assertThatThrownBy(() -> new RecallSets("classpath:recall-set-fixtures/broken/"))
                .hasMessageContaining("recall-sets/pair-sum.json");
    }

    @Test
    void aFileOfTheWrongShapeFailsStartup() {
        assertThatThrownBy(() -> new RecallSets("classpath:recall-set-fixtures/wrong-shape/"))
                .hasMessageContaining("recall-sets/pair-sum.json");
    }

    @Test
    void aLoadedSetIsServedParsed() {
        RecallSets recallSets = new RecallSets("classpath:recall-set-fixtures/valid/");

        assertThat(recallSets.set("pair-sum").orElseThrow().questions()).isEmpty();
        assertThat(recallSets.set("two-sum")).isEmpty();
    }

    @Test
    void noDirectoryMeansNoRecallSets() {
        assertThat(new RecallSets("classpath:recall-set-fixtures/none/").slugs()).isEmpty();
    }
}
