package com.company.jobportal.controller;

import com.company.jobportal.service.ActivityLogService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebSocketSecurityIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ActivityLogService activityLogService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newHttpClient();

    private String loginAndGetToken(String email, String password) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("email", email, "password", password));
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode());
        return objectMapper.readTree(resp.body()).get("token").asText();
    }

    private HttpResponse<String> requestTicket(String bearerToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/admin/ws-ticket"))
                .POST(HttpRequest.BodyPublishers.noBody());
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void wsTicketEndpoint_EnforcesAdminOnlyAndReturnsOpaqueTicket() throws Exception {
        // Unauthenticated -> 401
        HttpResponse<String> unauthResp = requestTicket(null);
        assertEquals(401, unauthResp.statusCode());

        // JOB_SEEKER -> 403
        String seekerToken = loginAndGetToken("seeker@example.com", "seeker123");
        HttpResponse<String> seekerResp = requestTicket(seekerToken);
        assertEquals(403, seekerResp.statusCode());

        // EMPLOYER -> 403
        String employerToken = loginAndGetToken("employer@techcorp.com", "employer123");
        HttpResponse<String> employerResp = requestTicket(employerToken);
        assertEquals(403, employerResp.statusCode());

        // ADMIN -> 200 with opaque ticket distinct from JWT
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");
        HttpResponse<String> adminResp = requestTicket(adminToken);
        assertEquals(200, adminResp.statusCode());

        JsonNode json = objectMapper.readTree(adminResp.body());
        String ticket = json.get("ticket").asText();
        assertNotNull(ticket);
        assertFalse(ticket.isBlank());
        assertNotEquals(adminToken, ticket);
        assertEquals(30, json.get("expiresInSeconds").asInt());
    }

    @Test
    void realWebSocketHandshake_ValidTicketAndApprovedOrigin_BroadcastsAndPreventsReplayAndBadOrigins() throws Exception {
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");
        StandardWebSocketClient wsClient = new StandardWebSocketClient();

        // 1. Missing ticket rejected
        WebSocketHttpHeaders approvedHeaders = new WebSocketHttpHeaders();
        approvedHeaders.setOrigin("http://localhost:8080");
        assertThrows(ExecutionException.class, () ->
                wsClient.execute(new TextWebSocketHandler(), approvedHeaders,
                        URI.create("ws://localhost:" + port + "/ws/activity")).get(5, TimeUnit.SECONDS));

        // 2. Unapproved origin rejected even with valid ticket
        String ticketForBadOrigin = objectMapper.readTree(requestTicket(adminToken).body()).get("ticket").asText();
        WebSocketHttpHeaders evilHeaders = new WebSocketHttpHeaders();
        evilHeaders.setOrigin("https://evil.example.com");
        assertThrows(ExecutionException.class, () ->
                wsClient.execute(new TextWebSocketHandler(), evilHeaders,
                        URI.create("ws://localhost:" + port + "/ws/activity?ticket=" + ticketForBadOrigin))
                        .get(5, TimeUnit.SECONDS));

        // 3. Valid ticket + approved origin connects and receives live ActivityLog broadcast
        String validTicket = objectMapper.readTree(requestTicket(adminToken).body()).get("ticket").asText();
        BlockingQueue<String> receivedMessages = new LinkedBlockingQueue<>();
        TextWebSocketHandler clientHandler = new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                receivedMessages.offer(message.getPayload());
            }
        };

        WebSocketSession session = wsClient.execute(
                clientHandler,
                approvedHeaders,
                URI.create("ws://localhost:" + port + "/ws/activity?ticket=" + validTicket)
        ).get(5, TimeUnit.SECONDS);

        try {
            assertTrue(session.isOpen());
            activityLogService.logActivity("admin@jobportal.com", "ADMIN", "WS_AUDIT_TEST", "Verified live broadcast");
            String payload = receivedMessages.poll(5, TimeUnit.SECONDS);
            assertNotNull(payload, "Authenticated ADMIN WebSocket session should receive broadcast");
            assertTrue(payload.contains("WS_AUDIT_TEST"));
        } finally {
            session.close();
        }

        // 4. Reusing the same ticket must fail
        assertThrows(ExecutionException.class, () ->
                wsClient.execute(new TextWebSocketHandler(), approvedHeaders,
                        URI.create("ws://localhost:" + port + "/ws/activity?ticket=" + validTicket))
                        .get(5, TimeUnit.SECONDS));
    }
}
