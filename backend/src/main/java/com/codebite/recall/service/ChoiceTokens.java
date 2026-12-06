package com.codebite.recall.service;

import com.codebite.problem.service.RecallSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Optional;

/**
 * The ids a Recall's page knows its choices by. A Recall Set's own choice ids say what a choice is
 * ({@code stops-early}), which would give the answer away in the network tab, so the page gets an
 * opaque token per choice instead: a keyed hash of the choice and its scope, one Recall (or one
 * ADMIN's previews), so a token seen in one Recall says nothing about the next. Stored answers keep
 * the set's choice ids.
 */
@Component
public class ChoiceTokens {

    private final SecretKeySpec key;

    public ChoiceTokens(@Value("${app.jwt.secret}") String secret) {
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /** The tokens of a stored Recall's choices. */
    public Scope forRecall(Long recallId) {
        return new Scope("recall:" + recallId);
    }

    /** The tokens of an ADMIN's preview choices, which have no Recall to be scoped to. */
    public Scope forPreview(Long userId) {
        return new Scope("preview:" + userId);
    }

    public final class Scope {
        private final String name;

        private Scope(String name) {
            this.name = name;
        }

        public String token(String questionId, String choiceId) {
            return ChoiceTokens.this.token(name + "\n" + questionId + "\n" + choiceId);
        }

        /** The choice of {@code question} whose token is {@code token}, if any. */
        public Optional<RecallSet.Choice> choice(RecallSet.Question question, String token) {
            return question.choices().stream().filter(c -> token(question.id(), c.id()).equals(token)).findFirst();
        }
    }

    private String token(String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] hash = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash).substring(0, 16);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
