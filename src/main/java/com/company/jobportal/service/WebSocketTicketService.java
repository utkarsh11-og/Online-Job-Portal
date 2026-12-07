package com.company.jobportal.service;

import java.util.Optional;

public interface WebSocketTicketService {

    record TicketIdentity(String email, String role) {
    }

    String issueTicket(String email, String role);

    Optional<TicketIdentity> consumeTicket(String ticket);
}
