package com.ridex.location.config;

import com.ridex.location.client.TripLocationAccessClient;
import com.ridex.location.dto.AuthenticatedUser;
import com.ridex.location.websocket.ActiveTripLocationSubscriptionRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class StompAuthenticationChannelInterceptorTest {

        private static final String JWT_SECRET = "01234567890123456789012345678901";

        private TripLocationAccessClient accessClient;
        private ActiveTripLocationSubscriptionRegistry registry;
        private StompAuthenticationChannelInterceptor interceptor;
        private MessageChannel channel;

        private UUID riderId;
        private UUID tripId;
        private UUID driverId;

        @BeforeEach
        void setUp() {
                accessClient = mock(TripLocationAccessClient.class);
                registry = mock(ActiveTripLocationSubscriptionRegistry.class);
                channel = mock(MessageChannel.class);

                interceptor = new StompAuthenticationChannelInterceptor(
                                JWT_SECRET,
                                accessClient,
                                registry);

                riderId = UUID.randomUUID();
                tripId = UUID.randomUUID();
                driverId = UUID.randomUUID();
        }

        private Message<byte[]> subscribeMessage(
                        String destination,
                        String role) {

                StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);

                accessor.setSessionId("session-1");
                accessor.setSubscriptionId("subscription-1");
                accessor.setDestination(destination);

                AuthenticatedUser user = new AuthenticatedUser(riderId, role);

                UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                                user, null, List.of());

                accessor.setUser(authentication);

                return MessageBuilder.createMessage(
                                new byte[0],
                                accessor.getMessageHeaders());
        }

        private String validDestination() {
                return "/user/queue/trips/" + tripId
                                + "/drivers/" + driverId + "/location";
        }

        @Test
        void allowsAuthorizedRiderSubscription() {
                when(accessClient.canRiderAccessLocation(
                                tripId, riderId, driverId))
                                .thenReturn(true);

                Message<byte[]> message = subscribeMessage(validDestination(), "RIDER");

                Message<?> result = interceptor.preSend(message, channel);

                assertNotNull(result);

                verify(accessClient).canRiderAccessLocation(
                                tripId, riderId, driverId);

                verify(registry).register(
                                "session-1",
                                "subscription-1",
                                riderId,
                                tripId,
                                driverId);
        }

        @Test
        void rejectsUnauthorizedRiderSubscription() {
                when(accessClient.canRiderAccessLocation(
                                tripId, riderId, driverId))
                                .thenReturn(false);

                Message<byte[]> message = subscribeMessage(validDestination(), "RIDER");

                assertThrows(
                                AccessDeniedException.class,
                                () -> interceptor.preSend(message, channel));

                verify(registry, never()).register(
                                anyString(),
                                anyString(),
                                any(),
                                any(),
                                any());
        }

        @Test
        void rejectsNonRiderSubscription() {
                Message<byte[]> message = subscribeMessage(validDestination(), "DRIVER");

                assertThrows(
                                AccessDeniedException.class,
                                () -> interceptor.preSend(message, channel));

                verifyNoInteractions(accessClient, registry);
        }

        @Test
        void rejectsMalformedDestination() {
                Message<byte[]> message = subscribeMessage("/topic/drivers/" + driverId + "/location", "RIDER");

                assertThrows(
                                AccessDeniedException.class,
                                () -> interceptor.preSend(message, channel));

                verifyNoInteractions(accessClient, registry);
        }

        @Test
        void rejectsSubscriptionWithoutAuthenticatedPrincipal() {
                StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);

                accessor.setSessionId("session-1");
                accessor.setSubscriptionId("subscription-1");
                accessor.setDestination(validDestination());

                Message<byte[]> message = MessageBuilder.createMessage(
                                new byte[0],
                                accessor.getMessageHeaders());

                assertThrows(
                                AccessDeniedException.class,
                                () -> interceptor.preSend(message, channel));

                verifyNoInteractions(accessClient, registry);
        }

        @Test
        void rejectsSubscriptionWithoutSessionId() {
                StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);

                accessor.setSubscriptionId("subscription-1");
                accessor.setDestination(validDestination());

                accessor.setUser(new UsernamePasswordAuthenticationToken(
                                new AuthenticatedUser(riderId, "RIDER"),
                                null,
                                List.of()));

                Message<byte[]> message = MessageBuilder.createMessage(
                                new byte[0],
                                accessor.getMessageHeaders());

                assertThrows(
                                AccessDeniedException.class,
                                () -> interceptor.preSend(message, channel));
        }

        @Test
        void unsubscribeRemovesSubscription() {
                StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.UNSUBSCRIBE);

                accessor.setSessionId("session-1");
                accessor.setSubscriptionId("subscription-1");

                Message<byte[]> message = MessageBuilder.createMessage(
                                new byte[0],
                                accessor.getMessageHeaders());

                interceptor.preSend(message, channel);

                verify(registry).remove(
                                "session-1",
                                "subscription-1");
        }

        @Test
        void disconnectRemovesAllSessionSubscriptions() {
                StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);

                accessor.setSessionId("session-1");

                Message<byte[]> message = MessageBuilder.createMessage(
                                new byte[0],
                                accessor.getMessageHeaders());

                interceptor.preSend(message, channel);

                verify(registry).removeSession("session-1");
        }

        @Test
        void rejectsClientSendCommand() {
                StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);

                accessor.setDestination("/app/location");

                Message<byte[]> message = MessageBuilder.createMessage(
                                new byte[0],
                                accessor.getMessageHeaders());

                assertThrows(
                                AccessDeniedException.class,
                                () -> interceptor.preSend(message, channel));
        }

        @Test
        void rejectsSubscriptionAfterTripCancellation() {

                when(accessClient.canRiderAccessLocation(
                                tripId, riderId, driverId))
                                .thenReturn(false);

                Message<byte[]> message = subscribeMessage(validDestination(), "RIDER");

                assertThrows(
                                AccessDeniedException.class,
                                () -> interceptor.preSend(message, channel));

                verify(accessClient).canRiderAccessLocation(
                                tripId, riderId, driverId);

                verify(registry, never()).register(
                                anyString(),
                                anyString(),
                                any(),
                                any(),
                                any());
        }
}
