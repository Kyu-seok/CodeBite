package com.codebite.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Actuator answers only on the management port, where Prometheus scrapes it without a token; on the
 * main port, the one nginx proxies and the LAN reaches in dev, it is a protected path like any other.
 * Both ports are real listeners here (port 0 picks a free one for each), since the management port
 * is a child context of its own that a MockMvc test never reaches. Spring Boot turns metrics export
 * off in tests; {@code @AutoConfigureObservability} turns it back on, so the Prometheus endpoint exists.
 */
@AutoConfigureObservability
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.server.port=0")
@ActiveProfiles("test")
class ActuatorPortTest {

    @LocalServerPort
    private int serverPort;

    @LocalManagementPort
    private int managementPort;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void theManagementPortIsNotTheMainPort() {
        assertThat(managementPort).isNotEqualTo(serverPort);
    }

    @Test
    void anAnonymousScrapeOfTheMainPortIsRefused() throws Exception {
        assertThat(get(serverPort, "/actuator/prometheus").statusCode()).isEqualTo(401);
        assertThat(get(serverPort, "/actuator/health").statusCode()).isEqualTo(401);
    }

    @Test
    void anAnonymousScrapeOfTheManagementPortGetsPrometheusText() throws Exception {
        HttpResponse<String> response = get(managementPort, "/actuator/prometheus");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("text/plain"));
        assertThat(response.body()).contains("application=\"codebite-backend\"");
    }

    @Test
    void healthAnswersAnonymouslyOnTheManagementPort() throws Exception {
        HttpResponse<String> response = get(managementPort, "/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\"");
    }

    @Test
    void theManagementPortServesNoApi() throws Exception {
        assertThat(get(managementPort, "/api/health").statusCode()).isEqualTo(404);
    }
}
