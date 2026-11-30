package com.codebite.config;

import com.codebite.auth.jwt.JwtAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    /**
     * The management port (actuator: health and prometheus) answers without a token: Prometheus
     * scrapes it anonymously, and only containers on the compose network reach it in production.
     * Ahead of the main chain, which refuses {@code /actuator/**} on the main port like any other
     * protected path.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain managementPortFilterChain(HttpSecurity http,
            ManagementPortRequestMatcher managementPort) throws Exception {
        return http
                .securityMatcher(managementPort)
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .cors(cors -> {})
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized"))
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/auth/oauth/*").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/oauth/*/callback").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/test-token").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/roadmap").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/problems", "/api/problems/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/problems/*/solutions").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/problems/*/walkthrough").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/solutions/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/solutions/*/comments").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/tags").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/sitemap.xml").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/leaderboard").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/problems/*/run").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/tutorial/milestones/*").permitAll()
                        // EventSource cannot send an Authorization header, so this endpoint
                        // authenticates itself from a short-lived, submission-scoped query token
                        // (see SseTokenService). Obtaining that token still requires a valid JWT.
                        .requestMatchers(HttpMethod.GET, "/api/submissions/*/stream").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
