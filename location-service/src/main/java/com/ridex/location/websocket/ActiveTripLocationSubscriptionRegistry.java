package com.ridex.location.websocket;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import com.ridex.location.dto.request.DriverLocationUpdate;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class ActiveTripLocationSubscriptionRegistry {

        private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

        private final Map<SubscriptionKey, ActiveSubscription> subscriptions = new HashMap<>();

        private record SubscriptionKey(
                        String sessionId,
                        String subscriptionId) {
        }

        private record ActiveSubscription(
                        String sessionId,
                        String subscriptionId,
                        UUID userId,
                        UUID tripId,
                        UUID driverId) {
        }

        private record Recipient(
                        UUID userId,
                        UUID tripId,
                        UUID driverId) {
        }

        public record RevocationMessage(
                        UUID tripId,
                        String reason,
                        Instant revokedAt) {
        }

        public synchronized void register(
                        String sessionId,
                        String subscriptionId,
                        UUID userId,
                        UUID tripId,
                        UUID driverId) {

                SubscriptionKey key = new SubscriptionKey(sessionId, subscriptionId);

                subscriptions.put(
                                key,
                                new ActiveSubscription(
                                                sessionId,
                                                subscriptionId,
                                                userId,
                                                tripId,
                                                driverId));

                log.info(
                                "Location subscription registered: tripId={}, riderId={}, driverId={}",
                                tripId,
                                userId,
                                driverId);
        }

        public synchronized void remove(
                        String sessionId,
                        String subscriptionId) {

                if (sessionId == null || subscriptionId == null) {
                        return;
                }

                subscriptions.remove(
                                new SubscriptionKey(sessionId, subscriptionId));
        }

        public synchronized void removeSession(String sessionId) {

                if (sessionId == null) {
                        return;
                }

                subscriptions.entrySet().removeIf(
                                entry -> entry.getValue()
                                                .sessionId()
                                                .equals(sessionId));
        }

        public synchronized void publishLocation(
                        UUID driverId,
                        DriverLocationUpdate location) {

                Set<Recipient> recipients = new HashSet<>();

                for (ActiveSubscription subscription : subscriptions.values()) {

                        if (!subscription.driverId().equals(driverId)) {
                                continue;
                        }

                        recipients.add(
                                        new Recipient(
                                                        subscription.userId(),
                                                        subscription.tripId(),
                                                        subscription.driverId()));
                }

                SimpMessagingTemplate messagingTemplate = messagingTemplateProvider.getObject();

                for (Recipient recipient : recipients) {

                        String destination = "/queue/trips/"
                                        + recipient.tripId()
                                        + "/drivers/"
                                        + recipient.driverId()
                                        + "/location";

                        messagingTemplate.convertAndSendToUser(
                                        recipient.userId().toString(),
                                        destination,
                                        location);
                }
        }

        public synchronized void revokeTrip(
                        UUID tripId,
                        String reason) {

                Set<UUID> affectedUsers = new HashSet<>();

                subscriptions.entrySet().removeIf(entry -> {

                        ActiveSubscription subscription = entry.getValue();

                        if (!subscription.tripId().equals(tripId)) {
                                return false;
                        }

                        affectedUsers.add(subscription.userId());

                        return true;
                });

                log.info(
                                "Location subscriptions revoked: tripId={}, affectedRiders={}",
                                tripId,
                                affectedUsers.size());

                RevocationMessage message = new RevocationMessage(
                                tripId,
                                reason,
                                Instant.now());

                if (affectedUsers.isEmpty()) {
                        return;
                }

                SimpMessagingTemplate messagingTemplate = messagingTemplateProvider.getObject();

                for (UUID userId : affectedUsers) {

                        try {
                                messagingTemplate.convertAndSendToUser(
                                                userId.toString(),
                                                "/queue/trip-location-revoked",
                                                message);

                        } catch (RuntimeException ex) {
                                log.error(
                                                "Could not send location revocation notification: tripId={}, riderId={}",
                                                tripId,
                                                userId,
                                                ex);
                        }
                }
        }

        @EventListener
        public void handleSessionDisconnect(
                        SessionDisconnectEvent event) {

                removeSession(event.getSessionId());
        }
}