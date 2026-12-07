package com.company.jobportal.config;

import com.company.jobportal.websocket.ActivityWebSocketHandler;
import com.company.jobportal.websocket.AuthenticationHandshakeInterceptor;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.Arrays;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final ActivityWebSocketHandler activityWebSocketHandler;
    private final AuthenticationHandshakeInterceptor authenticationHandshakeInterceptor;
    private final String[] allowedOrigins;

    public WebSocketConfig(
            ActivityWebSocketHandler activityWebSocketHandler,
            AuthenticationHandshakeInterceptor authenticationHandshakeInterceptor,
            @Value("${websocket.allowed-origins:}") String allowedOriginsProperty) {
        this.activityWebSocketHandler = activityWebSocketHandler;
        this.authenticationHandshakeInterceptor = authenticationHandshakeInterceptor;
        this.allowedOrigins = parseAndValidateOrigins(allowedOriginsProperty);
    }

    @PostConstruct
    public void validateOriginsConfiguration() {
        if (allowedOrigins.length == 0) {
            throw new IllegalStateException("websocket.allowed-origins must specify at least one explicit origin");
        }
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(activityWebSocketHandler, "/ws/activity")
                .setAllowedOrigins(allowedOrigins)
                .addInterceptors(authenticationHandshakeInterceptor);
    }

    public String[] getAllowedOrigins() {
        return allowedOrigins.clone();
    }

    private String[] parseAndValidateOrigins(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("websocket.allowed-origins must not be null or blank");
        }
        String[] parsed = Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        if (parsed.length == 0) {
            throw new IllegalStateException("websocket.allowed-origins must specify at least one explicit origin");
        }
        for (String origin : parsed) {
            if ("*".equals(origin) || origin.contains("*")) {
                throw new IllegalStateException("Wildcard origins are not permitted in websocket.allowed-origins");
            }
        }
        return parsed;
    }
}
