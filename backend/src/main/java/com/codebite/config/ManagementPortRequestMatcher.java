package com.codebite.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;

/**
 * Matches a request that came in on the management port ({@code management.server.port}), where
 * actuator lives apart from the API. Spring Boot runs that port as a child context and applies the
 * same security filter chains to it, so the chains tell the two ports apart by the port a request
 * arrived on. The port is the one the management server actually bound, learned when it starts, so
 * port 0 (a free one, in tests) works too. With no separate management port, nothing matches.
 */
@Component
public class ManagementPortRequestMatcher implements RequestMatcher, ApplicationListener<WebServerInitializedEvent> {

    private static final String MANAGEMENT_NAMESPACE = "management";

    private volatile int managementPort = -1;

    @Override
    public void onApplicationEvent(WebServerInitializedEvent event) {
        if (MANAGEMENT_NAMESPACE.equals(event.getApplicationContext().getServerNamespace())) {
            managementPort = event.getWebServer().getPort();
        }
    }

    @Override
    public boolean matches(HttpServletRequest request) {
        return managementPort > 0 && request.getLocalPort() == managementPort;
    }
}
