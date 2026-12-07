package com.company.jobportal.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class WebSocketTicketServiceImpl implements WebSocketTicketService {

    public static final Duration TICKET_TTL = Duration.ofSeconds(30);
    public static final int MAX_OUTSTANDING_TICKETS = 1000;
    public static final int MAX_TICKETS_PER_USER = 20;
    private static final int TICKET_BYTE_LENGTH = 32;
    public static final int MAX_TICKET_LENGTH = 128;

    private record TicketEntry(String email, String role, Instant expiresAt, long sequence) {
    }

    private final ConcurrentHashMap<String, TicketEntry> tickets = new ConcurrentHashMap<>();
    private final SecureRandom secureRandom = new SecureRandom();
    private final AtomicLong sequenceGenerator = new AtomicLong();
    private final Clock clock;

    @Autowired
    public WebSocketTicketServiceImpl() {
        this(Clock.systemUTC());
    }

    public WebSocketTicketServiceImpl(Clock clock) {
        this.clock = clock;
    }

    @Override
    public synchronized String issueTicket(String email, String role) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Authenticated user email is required");
        }
        String normalizedRole = normalizeRole(role);
        if (!"ROLE_ADMIN".equals(normalizedRole)) {
            throw new AccessDeniedException("Only ADMIN users may obtain activity WebSocket tickets");
        }

        Instant now = clock.instant();
        purgeExpiredTickets(now);

        // Enforce per-user cap by evicting the oldest active ticket for this user
        long userCount = tickets.values().stream()
                .filter(e -> email.equalsIgnoreCase(e.email()))
                .count();
        if (userCount >= MAX_TICKETS_PER_USER) {
            tickets.entrySet().stream()
                    .filter(e -> email.equalsIgnoreCase(e.getValue().email()))
                    .min(Comparator.comparing((Map.Entry<String, TicketEntry> e) -> e.getValue().expiresAt())
                            .thenComparingLong(e -> e.getValue().sequence()))
                    .map(Map.Entry::getKey)
                    .ifPresent(tickets::remove);
        }

        if (tickets.size() >= MAX_OUTSTANDING_TICKETS) {
            throw new IllegalStateException("Maximum outstanding WebSocket tickets reached; please retry");
        }

        byte[] randomBytes = new byte[TICKET_BYTE_LENGTH];
        secureRandom.nextBytes(randomBytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        tickets.put(ticket, new TicketEntry(email, normalizedRole, now.plus(TICKET_TTL), sequenceGenerator.incrementAndGet()));
        return ticket;
    }

    @Override
    public Optional<TicketIdentity> consumeTicket(String ticket) {
        if (ticket == null || ticket.isBlank() || ticket.length() > MAX_TICKET_LENGTH) {
            return Optional.empty();
        }
        for (int i = 0; i < ticket.length(); i++) {
            char ch = ticket.charAt(i);
            if (!((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')
                    || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_')) {
                return Optional.empty();
            }
        }

        Instant now = clock.instant();
        purgeExpiredTickets(now);

        TicketEntry entry = tickets.remove(ticket);
        if (entry == null) {
            return Optional.empty();
        }

        if (!now.isBefore(entry.expiresAt())) {
            return Optional.empty();
        }

        if (!"ROLE_ADMIN".equals(entry.role())) {
            return Optional.empty();
        }

        return Optional.of(new TicketIdentity(entry.email(), entry.role()));
    }

    public int getOutstandingTicketCount() {
        purgeExpiredTickets(clock.instant());
        return tickets.size();
    }

    private void purgeExpiredTickets(Instant now) {
        tickets.entrySet().removeIf(e -> !now.isBefore(e.getValue().expiresAt()));
    }

    private String normalizeRole(String role) {
        if (role == null || role.isBlank()) {
            return "";
        }
        String upper = role.trim().toUpperCase();
        return upper.startsWith("ROLE_") ? upper : "ROLE_" + upper;
    }
}
