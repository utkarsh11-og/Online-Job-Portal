package com.company.jobportal.websocket;

import com.company.jobportal.service.UserService;
import com.company.jobportal.service.WebSocketTicketService;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Optional;

@Component
public class AuthenticationHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_EMAIL = "wsUserEmail";
    public static final String ATTR_USER_ROLE = "wsUserRole";
    public static final String ATTR_AUTHENTICATED = "wsAuthenticated";

    private final WebSocketTicketService webSocketTicketService;
    private final UserService userService;

    public AuthenticationHandshakeInterceptor(WebSocketTicketService webSocketTicketService,
                                              UserService userService) {
        this.webSocketTicketService = webSocketTicketService;
        this.userService = userService;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String ticket = UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams()
                .getFirst("ticket");

        if (ticket == null || ticket.isBlank()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        Optional<WebSocketTicketService.TicketIdentity> identityOpt = webSocketTicketService.consumeTicket(ticket);
        if (identityOpt.isEmpty()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        WebSocketTicketService.TicketIdentity identity = identityOpt.get();
        UserDetails userDetails;
        try {
            userDetails = userService.loadUserByUsername(identity.email());
        } catch (UsernameNotFoundException ex) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        boolean isAdmin = userDetails.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (!isAdmin) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }

        attributes.put(ATTR_USER_EMAIL, userDetails.getUsername());
        attributes.put(ATTR_USER_ROLE, "ROLE_ADMIN");
        attributes.put(ATTR_AUTHENTICATED, Boolean.TRUE);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // No-op
    }
}
