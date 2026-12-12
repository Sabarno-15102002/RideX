package com.ridex.location.config;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.ridex.location.client.TripLocationAccessClient;
import com.ridex.location.dto.AuthenticatedUser;
import com.ridex.location.websocket.ActiveTripLocationSubscriptionRegistry;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;

@Component
public class StompAuthenticationChannelInterceptor implements ChannelInterceptor {

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final java.util.regex.Pattern LOCATION_DESTINATION = java.util.regex.Pattern.compile(
            "^/user/queue/trips/([0-9a-fA-F-]{36})/drivers/([0-9a-fA-F-]{36})/location$");

    private final SecretKey secretKey;
    private final TripLocationAccessClient tripLocationAccessClient;
    private final ActiveTripLocationSubscriptionRegistry subscriptionRegistry;

    public StompAuthenticationChannelInterceptor(
            @Value("${jwt.secret}") String jwtSecret,
            TripLocationAccessClient tripLocationAccessClient,
            ActiveTripLocationSubscriptionRegistry subscriptionRegistry) {

        this.secretKey = Keys.hmacShaKeyFor(
                jwtSecret.getBytes(StandardCharsets.UTF_8));

        this.tripLocationAccessClient = tripLocationAccessClient;
        this.subscriptionRegistry = subscriptionRegistry;
    }

    @Override
    public Message<?> preSend(
            Message<?> message,
            MessageChannel channel) {

        StompHeaderAccessor accessor = org.springframework.messaging.support.MessageHeaderAccessor
                .getAccessor(message, StompHeaderAccessor.class);

        if (accessor == null) {
            throw new AccessDeniedException("Invalid STOMP message");
        }

        StompCommand command = accessor.getCommand();

        if (command == null) {
            return message;
        }

        if (command == StompCommand.CONNECT) {
            authenticateConnection(accessor);
            return message;
        }

        if (command == StompCommand.SUBSCRIBE) {
            authorizeSubscription(accessor);
            return message;
        }

        // Clients are not allowed to publish messages to the broker.
        if (command == StompCommand.SEND) {
            throw new AccessDeniedException(
                    "Client message publishing is not allowed");
        }

        if (command == StompCommand.UNSUBSCRIBE) {

            subscriptionRegistry.remove(
                    accessor.getSessionId(),
                    accessor.getSubscriptionId());

            return message;
        }

        if (command == StompCommand.DISCONNECT) {

            subscriptionRegistry.removeSession(
                    accessor.getSessionId());

            return message;
        }

        return message;
    }

    private void authenticateConnection(
            StompHeaderAccessor accessor) {

        String authorization = accessor.getFirstNativeHeader(AUTHORIZATION_HEADER);

        if (authorization == null
                || !authorization.startsWith(BEARER_PREFIX)) {

            throw new AccessDeniedException(
                    "Bearer token required for WebSocket connection");
        }

        String token = authorization.substring(BEARER_PREFIX.length());

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(secretKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            UUID userId = UUID.fromString(claims.getSubject());
            String role = claims.get("role", String.class);

            if (role == null || role.isBlank()) {
                throw new AccessDeniedException(
                        "Token does not contain a valid role");
            }

            AuthenticatedUser principal = new AuthenticatedUser(userId, role);

            var authentication = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + role)));

            accessor.setUser(authentication);

        } catch (AccessDeniedException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AccessDeniedException(
                    "Invalid WebSocket authentication token",
                    ex);
        }
    }

    private void authorizeSubscription(
            StompHeaderAccessor accessor) {

        Principal principal = accessor.getUser();

        if (!(principal instanceof UsernamePasswordAuthenticationToken authentication)
                || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {

            throw new AccessDeniedException(
                    "Authenticated WebSocket session required");
        }

        if (!"RIDER".equals(user.getRole())) {
            throw new AccessDeniedException(
                    "Only riders may subscribe to driver locations");
        }

        String destination = accessor.getDestination();

        if (destination == null) {
            throw new AccessDeniedException(
                    "Subscription destination is required");
        }

        var matcher = LOCATION_DESTINATION.matcher(destination);

        if (!matcher.matches()) {
            throw new AccessDeniedException(
                    "Subscription destination is not allowed");
        }

        String sessionId = accessor.getSessionId();
        String subscriptionId = accessor.getSubscriptionId();

        if (sessionId == null || subscriptionId == null) {
            throw new AccessDeniedException(
                    "Invalid WebSocket subscription");
        }

        UUID tripId;
        UUID driverId;

        try {
            tripId = UUID.fromString(matcher.group(1));
            driverId = UUID.fromString(matcher.group(2));

        } catch (IllegalArgumentException ex) {

            throw new AccessDeniedException(
                    "Invalid trip or driver identifier",
                    ex);
        }

        try {

            boolean authorized = tripLocationAccessClient.canRiderAccessLocation(
                    tripId,
                    user.getUserId(),
                    driverId);

            if (!authorized) {
                throw new AccessDeniedException(
                        "Rider is not authorized to view this driver's location");
            }

        } catch (RestClientException ex) {

            throw new AccessDeniedException(
                    "Trip authorization service is unavailable",
                    ex);
        }

        // Register only after successful authorization.
        subscriptionRegistry.register(
                sessionId,
                subscriptionId,
                user.getUserId(),
                tripId,
                driverId);
    }
}