package com.company.jobportal.websocket;

import com.company.jobportal.model.ActivityLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ActivityWebSocketHandlerTest {

    private ActivityWebSocketHandler handler;

    @BeforeEach
    void setUp() {
        handler = new ActivityWebSocketHandler(null);
    }

    private WebSocketSession mockSession(String id, boolean open, Map<String, Object> attrs) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        lenient().when(session.isOpen()).thenReturn(open);
        lenient().when(session.getAttributes()).thenReturn(attrs);
        return session;
    }

    @Test
    void unauthenticatedAndNonAdminSessions_ClosedAndExcludedFromBroadcast() throws Exception {
        WebSocketSession unauth = mockSession("unauth-1", true, new HashMap<>());
        Map<String, Object> seekerAttrs = new HashMap<>();
        seekerAttrs.put(AuthenticationHandshakeInterceptor.ATTR_AUTHENTICATED, Boolean.TRUE);
        seekerAttrs.put(AuthenticationHandshakeInterceptor.ATTR_USER_EMAIL, "seeker@example.com");
        seekerAttrs.put(AuthenticationHandshakeInterceptor.ATTR_USER_ROLE, "ROLE_JOB_SEEKER");
        WebSocketSession nonAdmin = mockSession("seeker-1", true, seekerAttrs);

        handler.afterConnectionEstablished(unauth);
        handler.afterConnectionEstablished(nonAdmin);

        verify(unauth).close(CloseStatus.POLICY_VIOLATION);
        verify(nonAdmin).close(CloseStatus.POLICY_VIOLATION);

        handler.broadcastActivity(new ActivityLog("admin@jobportal.com", "ADMIN", "TEST", "Secret event"));

        verify(unauth, never()).sendMessage(any());
        verify(nonAdmin, never()).sendMessage(any());
    }

    @Test
    void authenticatedAdminSession_AcceptedAndReceivesBroadcasts() throws Exception {
        Map<String, Object> adminAttrs = new HashMap<>();
        adminAttrs.put(AuthenticationHandshakeInterceptor.ATTR_AUTHENTICATED, Boolean.TRUE);
        adminAttrs.put(AuthenticationHandshakeInterceptor.ATTR_USER_EMAIL, "admin@jobportal.com");
        adminAttrs.put(AuthenticationHandshakeInterceptor.ATTR_USER_ROLE, "ROLE_ADMIN");
        WebSocketSession adminSession = mockSession("admin-1", true, adminAttrs);

        handler.afterConnectionEstablished(adminSession);
        verify(adminSession, never()).close(any());

        handler.broadcastActivity(new ActivityLog("seeker@example.com", "JOB_SEEKER", "USER_LOGIN", "Logged in"));
        verify(adminSession, times(1)).sendMessage(any(TextMessage.class));
    }

    @Test
    void closedSessionRemovedAndClientMessagesCannotAlterIdentity() throws Exception {
        Map<String, Object> adminAttrs = new HashMap<>();
        adminAttrs.put(AuthenticationHandshakeInterceptor.ATTR_AUTHENTICATED, Boolean.TRUE);
        adminAttrs.put(AuthenticationHandshakeInterceptor.ATTR_USER_EMAIL, "admin@jobportal.com");
        adminAttrs.put(AuthenticationHandshakeInterceptor.ATTR_USER_ROLE, "ROLE_ADMIN");
        WebSocketSession adminSession = mockSession("admin-2", true, adminAttrs);

        handler.afterConnectionEstablished(adminSession);

        // Client message attempting to spoof identity must not alter attributes
        handler.handleTextMessage(adminSession, new TextMessage("{\"role\":\"SUPERUSER\",\"email\":\"spoof@evil.com\"}"));
        assertEquals("admin@jobportal.com", adminAttrs.get(AuthenticationHandshakeInterceptor.ATTR_USER_EMAIL));
        assertEquals("ROLE_ADMIN", adminAttrs.get(AuthenticationHandshakeInterceptor.ATTR_USER_ROLE));

        // Closing removes session from broadcast list
        handler.afterConnectionClosed(adminSession, CloseStatus.NORMAL);
        handler.broadcastActivity(new ActivityLog("admin@jobportal.com", "ADMIN", "TEST", "After close"));
        verify(adminSession, never()).sendMessage(any());
    }
}
