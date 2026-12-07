package com.company.jobportal.websocket;

import com.company.jobportal.model.ActivityLog;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class ActivityWebSocketHandler extends TextWebSocketHandler {

    private static final Logger logger = LoggerFactory.getLogger(ActivityWebSocketHandler.class);
    private final ObjectMapper objectMapper;
    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();

    public ActivityWebSocketHandler(@Autowired(required = false) ObjectMapper objectMapper) {
        if (objectMapper != null) {
            this.objectMapper = objectMapper;
        } else {
            this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        }
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        if (!isAuthenticatedAdminSession(session)) {
            logger.warn("Rejecting unauthenticated or non-ADMIN WebSocket session {}", session != null ? session.getId() : "null");
            if (session != null && session.isOpen()) {
                session.close(CloseStatus.POLICY_VIOLATION);
            }
            return;
        }
        sessions.add(session);
        logger.info("New authenticated ADMIN WebSocket session connected: {}", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        // Inbound client messages cannot alter session identity or authorization.
        if (!isAuthenticatedAdminSession(session)) {
            sessions.remove(session);
            if (session != null && session.isOpen()) {
                session.close(CloseStatus.POLICY_VIOLATION);
            }
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        logger.info("WebSocket session closed: {} with status: {}", session != null ? session.getId() : "null", status);
    }

    /**
     * Broadcast activity log only to open, authenticated ADMIN sessions.
     */
    public void broadcastActivity(ActivityLog activity) {
        try {
            String json = objectMapper.writeValueAsString(activity);
            TextMessage message = new TextMessage(json);

            List<WebSocketSession> sessionCopy = new CopyOnWriteArrayList<>(sessions);
            for (WebSocketSession session : sessionCopy) {
                if (!isAuthenticatedAdminSession(session) || !session.isOpen()) {
                    sessions.remove(session);
                    continue;
                }
                try {
                    session.sendMessage(message);
                } catch (IOException e) {
                    logger.error("Error sending activity to WebSocket session {}", session.getId(), e);
                    sessions.remove(session);
                }
            }
        } catch (IOException e) {
            logger.error("Error broadcasting activity to WebSocket clients", e);
        }
    }

    private boolean isAuthenticatedAdminSession(WebSocketSession session) {
        if (session == null) {
            return false;
        }
        Map<String, Object> attrs = session.getAttributes();
        if (attrs == null) {
            return false;
        }
        Object authenticated = attrs.get(AuthenticationHandshakeInterceptor.ATTR_AUTHENTICATED);
        Object role = attrs.get(AuthenticationHandshakeInterceptor.ATTR_USER_ROLE);
        Object email = attrs.get(AuthenticationHandshakeInterceptor.ATTR_USER_EMAIL);
        return Boolean.TRUE.equals(authenticated)
                && "ROLE_ADMIN".equals(role)
                && email instanceof String s
                && !s.isBlank();
    }
}
