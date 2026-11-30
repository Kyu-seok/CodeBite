package com.codebite.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaTopicConfig {

    @Bean
    public NewTopic submissionTopic(@Value("${app.kafka.topic.submission}") String topic) {
        return TopicBuilder.name(topic)
                .partitions(3)
                .replicas(1)
                .build();
    }

    /**
     * Admin bulk validation. Isolated from user traffic so a large batch cannot occupy every
     * partition of submission-events and starve real submissions. One partition is deliberate:
     * admin work should trickle, not compete with users for Judge0.
     */
    @Bean
    public NewTopic submissionAdminTopic(
            @Value("${app.kafka.topic.submission-admin}") String topic) {
        return TopicBuilder.name(topic)
                .partitions(1)
                .replicas(1)
                .build();
    }

    /**
     * Result fan-out. The SSE push reads it in a single-member group per backend replica, so each
     * replica reads all 3 partitions. Stats, streaks and Solution Commits read it as work queues, one
     * shared group each, so their partitions are split among the replicas.
     */
    @Bean
    public NewTopic submissionResultsTopic(
            @Value("${app.kafka.topic.submission-results}") String topic) {
        return TopicBuilder.name(topic)
                .partitions(3)
                .replicas(1)
                .build();
    }

    /**
     * Import requests (one per GitHub Link at most, ever). One partition: Imports are rare and each
     * is a single push, so there is nothing to parallelise.
     */
    @Bean
    public NewTopic gitHubImportTopic(@Value("${app.kafka.topic.github-import}") String topic) {
        return TopicBuilder.name(topic)
                .partitions(1)
                .replicas(1)
                .build();
    }
}
