package com.company.jobportal.websocket;

import com.company.jobportal.model.User;
import com.company.jobportal.security.UserDetailsImpl;
import com.company.jobportal.service.UserService;
import com.company.jobportal.service.WebSocketTicketServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.WebSocketHandler;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthenticationHandshakeInterceptorTest {

    @Mock
    private UserService userService;

    @Mock
    private WebSocketHandler wsHandler;

    private AtomicReference<Instant> clockRef;
    private WebSocketTicketServiceImpl ticketService;
    private AuthenticationHandshakeInterceptor interceptor;

    @BeforeEach
    void setUp() {
        clockRef = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return clockRef.get();
            }
        };
        ticketService = new WebSocketTicketServiceImpl(mutableClock) {
        };
        interceptor = new AuthenticationHandshakeInterceptor(ticketService, userService);
    }

    private ServerHttpRequest requestWithUri(String query) {
        MockHttpServletRequest servletReq = new MockHttpServletRequest("GET", "/ws/activity");
        if (query != null) {
            servletReq.setQueryString(query);
        }
        return new ServletServerHttpRequest(servletReq);
    }

    @Test
    void beforeHandshake_MissingOrInvalidTicket_Rejected() {
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        assertFalse(interceptor.beforeHandshake(requestWithUri(null), new ServletServerHttpResponse(res1), wsHandler, new HashMap<>()));
        assertEquals(HttpStatus.UNAUTHORIZED.value(), res1.getStatus());

        MockHttpServletResponse res2 = new MockHttpServletResponse();
        assertFalse(interceptor.beforeHandshake(requestWithUri("ticket=invalid-ticket"), new ServletServerHttpResponse(res2), wsHandler, new HashMap<>()));
        assertEquals(HttpStatus.UNAUTHORIZED.value(), res2.getStatus());
    }

    @Test
    void beforeHandshake_ExpiredAndReusedTickets_Rejected() {
        User admin = new User();
        admin.setEmail("admin@jobportal.com");
        admin.setRole("ADMIN");
        when(userService.loadUserByUsername("admin@jobportal.com")).thenReturn(new UserDetailsImpl(admin));

        String expiredTicket = ticketService.issueTicket("admin@jobportal.com", "ADMIN");
        clockRef.set(clockRef.get().plusSeconds(31));

        MockHttpServletResponse expiredRes = new MockHttpServletResponse();
        assertFalse(interceptor.beforeHandshake(requestWithUri("ticket=" + expiredTicket),
                new ServletServerHttpResponse(expiredRes), wsHandler, new HashMap<>()));
        assertEquals(HttpStatus.UNAUTHORIZED.value(), expiredRes.getStatus());

        String validTicket = ticketService.issueTicket("admin@jobportal.com", "ADMIN");
        Map<String, Object> attrs = new HashMap<>();
        MockHttpServletResponse okRes = new MockHttpServletResponse();
        assertTrue(interceptor.beforeHandshake(requestWithUri("ticket=" + validTicket),
                new ServletServerHttpResponse(okRes), wsHandler, attrs));

        MockHttpServletResponse reuseRes = new MockHttpServletResponse();
        assertFalse(interceptor.beforeHandshake(requestWithUri("ticket=" + validTicket),
                new ServletServerHttpResponse(reuseRes), wsHandler, new HashMap<>()));
        assertEquals(HttpStatus.UNAUTHORIZED.value(), reuseRes.getStatus());
    }

    @Test
    void beforeHandshake_ValidAdminTicket_StoresVerifiedIdentityAndIgnoresSpoofParams() {
        User admin = new User();
        admin.setEmail("admin@jobportal.com");
        admin.setRole("ADMIN");
        when(userService.loadUserByUsername("admin@jobportal.com")).thenReturn(new UserDetailsImpl(admin));

        String ticket = ticketService.issueTicket("admin@jobportal.com", "ADMIN");
        Map<String, Object> attrs = new HashMap<>();
        MockHttpServletResponse res = new MockHttpServletResponse();

        boolean allowed = interceptor.beforeHandshake(
                requestWithUri("ticket=" + ticket + "&email=spoof@evil.com&role=SUPERUSER"),
                new ServletServerHttpResponse(res), wsHandler, attrs);

        assertTrue(allowed);
        assertEquals(Boolean.TRUE, attrs.get(AuthenticationHandshakeInterceptor.ATTR_AUTHENTICATED));
        assertEquals("admin@jobportal.com", attrs.get(AuthenticationHandshakeInterceptor.ATTR_USER_EMAIL));
        assertEquals("ROLE_ADMIN", attrs.get(AuthenticationHandshakeInterceptor.ATTR_USER_ROLE));
    }

    @Test
    void beforeHandshake_NonAdminResolvedUser_RejectedWithForbidden() {
        User demotedUser = new User();
        demotedUser.setEmail("former-admin@jobportal.com");
        demotedUser.setRole("JOB_SEEKER");
        when(userService.loadUserByUsername("former-admin@jobportal.com")).thenReturn(new UserDetailsImpl(demotedUser));

        String ticket = ticketService.issueTicket("former-admin@jobportal.com", "ADMIN");
        Map<String, Object> attrs = new HashMap<>();
        MockHttpServletResponse res = new MockHttpServletResponse();

        boolean allowed = interceptor.beforeHandshake(
                requestWithUri("ticket=" + ticket),
                new ServletServerHttpResponse(res), wsHandler, attrs);

        assertFalse(allowed);
        assertEquals(HttpStatus.FORBIDDEN.value(), res.getStatus());
        assertTrue(attrs.isEmpty());
    }
}
