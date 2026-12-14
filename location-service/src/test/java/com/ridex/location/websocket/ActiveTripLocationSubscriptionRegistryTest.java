package com.ridex.location.websocket;

import com.ridex.location.dto.request.DriverLocationUpdate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ActiveTripLocationSubscriptionRegistryTest {

        private SimpMessagingTemplate messagingTemplate;
        private ActiveTripLocationSubscriptionRegistry registry;

        private UUID riderId;
        private UUID driverId;
        private UUID tripId;

        @BeforeEach
        @SuppressWarnings("unchecked")
        void setUp() {
                messagingTemplate = mock(SimpMessagingTemplate.class);

                ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider = mock(ObjectProvider.class);

                when(messagingTemplateProvider.getObject())
                                .thenReturn(messagingTemplate);

                registry = new ActiveTripLocationSubscriptionRegistry(
                                messagingTemplateProvider);

                riderId = UUID.randomUUID();
                driverId = UUID.randomUUID();
                tripId = UUID.randomUUID();
        }

        @Test
        void publishLocation_sendsUpdateToMatchingTripSubscriber() {
                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, driverId);

                DriverLocationUpdate update = new DriverLocationUpdate(
                                driverId, 12.9, 77.6, Instant.now());

                registry.publishLocation(driverId, update);

                verify(messagingTemplate).convertAndSendToUser(
                                riderId.toString(),
                                "/queue/trips/" + tripId + "/drivers/" + driverId + "/location",
                                update);
        }

        @Test
        void publishLocation_doesNotSendToUnrelatedDriverSubscribers() {
                UUID anotherDriverId = UUID.randomUUID();

                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, anotherDriverId);

                registry.publishLocation(
                                driverId,
                                new DriverLocationUpdate(
                                                driverId, 12.9, 77.6, Instant.now()));

                verifyNoInteractions(messagingTemplate);
        }

        @Test
        void publishLocation_deduplicatesMultipleSubscriptionsForSameRecipient() {
                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, driverId);

                registry.register(
                                "session-2", "subscription-2",
                                riderId, tripId, driverId);

                DriverLocationUpdate update = new DriverLocationUpdate(
                                driverId, 12.9, 77.6, Instant.now());

                registry.publishLocation(driverId, update);

                verify(messagingTemplate, times(1)).convertAndSendToUser(
                                eq(riderId.toString()),
                                eq("/queue/trips/" + tripId + "/drivers/" + driverId + "/location"),
                                eq(update));
        }

        @Test
        void revokeTrip_removesSubscriptionsAndNotifiesAffectedRiders() {
                UUID anotherRiderId = UUID.randomUUID();

                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, driverId);

                registry.register(
                                "session-2", "subscription-2",
                                anotherRiderId, tripId, driverId);

                registry.revokeTrip(tripId, "TRIP_CANCELLED");

                verify(messagingTemplate, times(2)).convertAndSendToUser(
                                anyString(),
                                eq("/queue/trip-location-revoked"),
                                any(ActiveTripLocationSubscriptionRegistry.RevocationMessage.class));

                DriverLocationUpdate update = new DriverLocationUpdate(
                                driverId, 12.9, 77.6, Instant.now());

                registry.publishLocation(driverId, update);

                // Both subscriptions were revoked.
                verify(messagingTemplate, times(2)).convertAndSendToUser(
                                anyString(),
                                eq("/queue/trip-location-revoked"),
                                any(ActiveTripLocationSubscriptionRegistry.RevocationMessage.class));
        }

        @Test
        void revokeTrip_doesNotRemoveSubscriptionsForOtherTrips() {
                UUID anotherTripId = UUID.randomUUID();
                UUID anotherDriverId = UUID.randomUUID();

                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, driverId);

                registry.register(
                                "session-2", "subscription-2",
                                riderId, anotherTripId, anotherDriverId);

                registry.revokeTrip(tripId, "TRIP_CANCELLED");

                DriverLocationUpdate update = new DriverLocationUpdate(
                                anotherDriverId, 12.9, 77.6, Instant.now());

                registry.publishLocation(anotherDriverId, update);

                verify(messagingTemplate).convertAndSendToUser(
                                riderId.toString(),
                                "/queue/trips/" + anotherTripId
                                                + "/drivers/" + anotherDriverId + "/location",
                                update);
        }

        @Test
        void revokeTrip_isIdempotent() {
                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, driverId);

                assertDoesNotThrow(() -> {
                        registry.revokeTrip(tripId, "TRIP_CANCELLED");
                        registry.revokeTrip(tripId, "TRIP_CANCELLED");
                });

                verify(messagingTemplate, times(1)).convertAndSendToUser(
                                eq(riderId.toString()),
                                eq("/queue/trip-location-revoked"),
                                any(ActiveTripLocationSubscriptionRegistry.RevocationMessage.class));
        }

        @Test
        void removeSession_removesAllSubscriptionsForSession() {
                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, driverId);

                registry.register(
                                "session-1", "subscription-2",
                                riderId, tripId, driverId);

                registry.register(
                                "session-2", "subscription-3",
                                riderId, tripId, driverId);

                registry.removeSession("session-1");

                registry.publishLocation(
                                driverId,
                                new DriverLocationUpdate(
                                                driverId, 12.9, 77.6, Instant.now()));

                verify(messagingTemplate, times(1)).convertAndSendToUser(
                                eq(riderId.toString()),
                                anyString(),
                                any(DriverLocationUpdate.class));
        }

        @Test
        void removeSubscription_removesOnlySpecifiedSubscription() {
                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, driverId);

                registry.register(
                                "session-1", "subscription-2",
                                riderId, tripId, driverId);

                registry.remove("session-1", "subscription-1");

                registry.publishLocation(
                                driverId,
                                new DriverLocationUpdate(
                                                driverId, 12.9, 77.6, Instant.now()));

                verify(messagingTemplate, times(1)).convertAndSendToUser(
                                eq(riderId.toString()),
                                anyString(),
                                any(DriverLocationUpdate.class));
        }

        @Test
        void removeHandlesNullArguments() {
                registry.register(
                                "session-1", "subscription-1",
                                riderId, tripId, driverId);

                assertDoesNotThrow(() -> registry.remove(null, "subscription-1"));
                assertDoesNotThrow(() -> registry.remove("session-1", null));
                assertDoesNotThrow(() -> registry.removeSession(null));

                registry.publishLocation(
                                driverId,
                                new DriverLocationUpdate(
                                                driverId, 12.9, 77.6, Instant.now()));

                verify(messagingTemplate).convertAndSendToUser(
                                eq(riderId.toString()),
                                anyString(),
                                any(DriverLocationUpdate.class));
        }

        @Test
        void revokeTrip_handlesUnknownTrip() {
                assertDoesNotThrow(
                                () -> registry.revokeTrip(UUID.randomUUID(), "TRIP_CANCELLED"));

                verifyNoInteractions(messagingTemplate);
        }
}
