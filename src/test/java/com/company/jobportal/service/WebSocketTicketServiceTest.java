package com.company.jobportal.service;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class WebSocketTicketServiceTest {

    private static class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(t -> t.plusSeconds(seconds));
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    @Test
    void issueTicket_GeneratesUnpredictableOpaqueTicketsAndBindsAdminIdentity() {
        WebSocketTicketServiceImpl service = new WebSocketTicketServiceImpl();
        Set<String> generated = new HashSet<>();

        for (int i = 0; i < 20; i++) {
            String ticket = service.issueTicket("admin@jobportal.com", "ADMIN");
            assertNotNull(ticket);
            assertTrue(ticket.length() >= 43);
            assertTrue(generated.add(ticket), "Tickets must be unique and unpredictable");
        }

        String singleTicket = generated.iterator().next();
        Optional<WebSocketTicketService.TicketIdentity> identity = service.consumeTicket(singleTicket);
        assertTrue(identity.isPresent());
        assertEquals("admin@jobportal.com", identity.get().email());
        assertEquals("ROLE_ADMIN", identity.get().role());
    }

    @Test
    void issueTicket_NonAdminRole_ThrowsAccessDenied() {
        WebSocketTicketServiceImpl service = new WebSocketTicketServiceImpl();

        assertThrows(AccessDeniedException.class, () -> service.issueTicket("seeker@example.com", "JOB_SEEKER"));
        assertThrows(AccessDeniedException.class, () -> service.issueTicket("employer@techcorp.com", "EMPLOYER"));
    }

    @Test
    void consumeTicket_SingleUseAndUnknownTicketRejected() {
        WebSocketTicketServiceImpl service = new WebSocketTicketServiceImpl();
        String ticket = service.issueTicket("admin@jobportal.com", "ROLE_ADMIN");

        assertTrue(service.consumeTicket(ticket).isPresent());
        assertTrue(service.consumeTicket(ticket).isEmpty(), "Reused ticket must be rejected");
        assertTrue(service.consumeTicket("unknown-ticket-value").isEmpty());
        assertTrue(service.consumeTicket(null).isEmpty());
        assertTrue(service.consumeTicket("   ").isEmpty());
    }

    @Test
    void consumeTicket_ExpiresAfter30Seconds() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-06T10:00:00Z"));
        WebSocketTicketServiceImpl service = new WebSocketTicketServiceImpl(clock);

        String validTicket = service.issueTicket("admin@jobportal.com", "ADMIN");
        clock.advanceSeconds(29);
        assertTrue(service.consumeTicket(validTicket).isPresent(), "Ticket should be valid at 29 seconds");

        String expiredTicket = service.issueTicket("admin@jobportal.com", "ADMIN");
        clock.advanceSeconds(30);
        assertTrue(service.consumeTicket(expiredTicket).isEmpty(), "Ticket must expire at 30 seconds");

        String longExpiredTicket = service.issueTicket("admin@jobportal.com", "ADMIN");
        clock.advanceSeconds(45);
        assertTrue(service.consumeTicket(longExpiredTicket).isEmpty(), "Expired ticket must be rejected");
    }

    @Test
    void consumeTicket_ConcurrentConsumptionSucceedsOnlyOnce() throws Exception {
        WebSocketTicketServiceImpl service = new WebSocketTicketServiceImpl();
        String ticket = service.issueTicket("admin@jobportal.com", "ROLE_ADMIN");

        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Optional<WebSocketTicketService.TicketIdentity>>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                startGate.await();
                return service.consumeTicket(ticket);
            }));
        }

        startGate.countDown();
        int successCount = 0;
        for (Future<Optional<WebSocketTicketService.TicketIdentity>> future : futures) {
            if (future.get().isPresent()) {
                successCount++;
            }
        }
        pool.shutdown();

        assertEquals(1, successCount, "Only one concurrent consumer may redeem a single-use ticket");
    }

    @Test
    void issueTicket_EnforcesPerUserOutstandingLimitAndEvictsOldest() {
        WebSocketTicketServiceImpl service = new WebSocketTicketServiceImpl();
        List<String> issued = new ArrayList<>();
        for (int i = 0; i < WebSocketTicketServiceImpl.MAX_TICKETS_PER_USER + 2; i++) {
            issued.add(service.issueTicket("admin@jobportal.com", "ADMIN"));
        }

        assertEquals(WebSocketTicketServiceImpl.MAX_TICKETS_PER_USER, service.getOutstandingTicketCount());
        assertTrue(service.consumeTicket(issued.get(0)).isEmpty(), "Oldest ticket should be evicted");
        assertTrue(service.consumeTicket(issued.get(1)).isEmpty(), "Second oldest ticket should be evicted");
        assertTrue(service.consumeTicket(issued.get(issued.size() - 1)).isPresent(), "Latest ticket should remain valid");
    }

    @Test
    void issueTicket_EnforcesGlobalOutstandingLimitAndPurgesExpired() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-06T10:00:00Z"));
        WebSocketTicketServiceImpl service = new WebSocketTicketServiceImpl(clock);

        int adminCount = WebSocketTicketServiceImpl.MAX_OUTSTANDING_TICKETS / WebSocketTicketServiceImpl.MAX_TICKETS_PER_USER;
        for (int a = 0; a < adminCount; a++) {
            for (int k = 0; k < WebSocketTicketServiceImpl.MAX_TICKETS_PER_USER; k++) {
                service.issueTicket("admin" + a + "@jobportal.com", "ADMIN");
            }
        }

        assertEquals(WebSocketTicketServiceImpl.MAX_OUTSTANDING_TICKETS, service.getOutstandingTicketCount());
        assertThrows(IllegalStateException.class, () -> service.issueTicket("overflow@jobportal.com", "ADMIN"));

        clock.advanceSeconds(31);
        String fresh = service.issueTicket("overflow@jobportal.com", "ADMIN");
        assertNotNull(fresh);
        assertEquals(1, service.getOutstandingTicketCount());
    }

    @Test
    void consumeTicket_RejectsMalformedAndOversizedTickets() {
        WebSocketTicketServiceImpl service = new WebSocketTicketServiceImpl();

        assertTrue(service.consumeTicket("").isEmpty());
        assertTrue(service.consumeTicket("abc$def+ghi/=").isEmpty());
        assertTrue(service.consumeTicket("ticket\nwith\nnewline").isEmpty());
        assertTrue(service.consumeTicket("a".repeat(WebSocketTicketServiceImpl.MAX_TICKET_LENGTH + 1)).isEmpty());
    }
}
