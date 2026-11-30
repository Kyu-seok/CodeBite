package com.codebite.worker.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The backend and worker each read the same topics and Judge0 polling settings from their own
 * application.yml. A name changed in one file alone would leave the backend publishing where no
 * worker listens, so every {@code app.kafka.topic.*} and {@code app.judge0.poll-*} key both files
 * define must be written the same way in both (placeholder and default included).
 */
class SharedConfigTest {

    // Gradle runs a module's tests from the module's directory.
    private static final Properties WORKER = load("src/main/resources/application.yml");
    private static final Properties BACKEND = load("../backend/src/main/resources/application.yml");

    @Test
    void bothModulesNameEveryTopicTheyShareTheSame() {
        Map<String, String> shared = sharedUnder("app.kafka.topic.");

        assertThat(shared).containsKeys(
                "app.kafka.topic.submission", "app.kafka.topic.submission-admin", "app.kafka.topic.submission-results");
        assertThat(differences(shared.keySet())).isEmpty();
    }

    @Test
    void bothModulesPollJudge0TheSameWay() {
        Map<String, String> shared = sharedUnder("app.judge0.poll-");

        assertThat(shared).containsKeys("app.judge0.poll-interval-ms", "app.judge0.poll-timeout-ms");
        assertThat(differences(shared.keySet())).isEmpty();
    }

    @Test
    void theWorkersBaseProfileHasNoJudge0Default() {
        // A production worker started without JUDGE0_URL must fail, not grade on a dev machine's Judge0.
        assertThat(WORKER.getProperty("app.judge0.url")).isEqualTo("${JUDGE0_URL}");
    }

    private static Map<String, String> sharedUnder(String prefix) {
        Map<String, String> shared = new TreeMap<>();
        for (String key : WORKER.stringPropertyNames()) {
            if (key.startsWith(prefix) && BACKEND.containsKey(key)) {
                shared.put(key, WORKER.getProperty(key));
            }
        }
        return shared;
    }

    private static Set<String> differences(Set<String> keys) {
        Set<String> differing = new TreeSet<>();
        for (String key : keys) {
            if (!WORKER.getProperty(key).equals(BACKEND.getProperty(key))) {
                differing.add(key + ": worker " + WORKER.getProperty(key) + ", backend " + BACKEND.getProperty(key));
            }
        }
        return differing;
    }

    private static Properties load(String path) {
        Resource file = new FileSystemResource(path);
        if (!file.exists()) {
            throw new IllegalStateException(path + " not found from " + new FileSystemResource(".").getFile().getAbsolutePath());
        }
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(file);
        return yaml.getObject();
    }
}
