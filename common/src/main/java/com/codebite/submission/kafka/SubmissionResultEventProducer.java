package com.codebite.submission.kafka;

import com.codebite.submission.event.SubmissionResultEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Publishes a {@link SubmissionResultEvent} to {@code submission-results}, keyed by submission id,
 * only once the transaction that moved the row has committed. The one producer of that topic, in
 * both apps: the worker announces grades ({@code SubmissionConsumer}) and retry failures
 * ({@code SubmissionFailureRecoverer}); the backend announces the re-drive sweep's Abandoned
 * submissions ({@code SubmissionAbandoner}), so an SSE client waiting on one is released and stats
 * recompute instead of waiting for the user's next submission.
 *
 * <p>Bound to AFTER_COMMIT: a transaction can still roll back after the row is written (a rolled-back
 * grade stays PENDING for redelivery), and announcing it inline would announce a status that was
 * never persisted. A failed publish is logged, never rethrown: the row is already durable in
 * PostgreSQL and clients fall back to polling, while throwing would fail a committed transaction.
 *
 * <p>Off with {@code app.kafka.enabled=false}, which only the backend sets.
 */
@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class SubmissionResultEventProducer {

    private static final Logger log = LoggerFactory.getLogger(SubmissionResultEventProducer.class);

    private final KafkaTemplate<String, SubmissionResultEvent> kafkaTemplate;
    private final String topic;

    public SubmissionResultEventProducer(KafkaTemplate<String, SubmissionResultEvent> kafkaTemplate,
                                         @Value("${app.kafka.topic.submission-results}") String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSubmissionCompleted(SubmissionResultEvent event) {
        try {
            kafkaTemplate.send(topic, String.valueOf(event.submissionId()), event)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.warn("Could not publish result for submission {}; "
                                    + "clients fall back to polling", event.submissionId(), ex);
                        }
                    });
        } catch (Exception e) {
            log.warn("Could not publish result for submission {}", event.submissionId(), e);
        }
    }
}
