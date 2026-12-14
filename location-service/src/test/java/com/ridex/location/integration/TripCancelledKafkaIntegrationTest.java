
package com.ridex.location.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.location.dto.request.DriverLocationUpdate;
import com.ridex.location.event.TripCancelledEvent;
import com.ridex.location.websocket.ActiveTripLocationSubscriptionRegistry;
import com.ridex.location.websocket.ActiveTripLocationSubscriptionRegistry.RevocationMessage;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = {
                "eureka.client.enabled=false",
                "spring.cloud.discovery.enabled=false",
                "management.health.redis.enabled=false"
})
@EnableAutoConfiguration(exclude = {
                DataSourceAutoConfiguration.class,
                HibernateJpaAutoConfiguration.class
})
class TripCancelledKafkaIntegrationTest {

        private static final String TOPIC = "trip.cancelled";
        private static final String GROUP_ID = "location-service";

        private static final KafkaContainer KAFKA = new KafkaContainer(
                        DockerImageName.parse("apache/kafka-native:3.8.0"));

        private static final GenericContainer<?> REDIS = new GenericContainer<>(
                        DockerImageName.parse("redis:7-alpine"))
                        .withExposedPorts(6379);

        static {
                KAFKA.start();
                REDIS.start();
        }

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {

                registry.add(
                                "spring.kafka.bootstrap-servers",
                                KAFKA::getBootstrapServers);

                registry.add(
                                "spring.data.redis.host",
                                REDIS::getHost);

                registry.add(
                                "spring.data.redis.port",
                                REDIS::getFirstMappedPort);
        }

        @Autowired
        @Qualifier("stringRedisTemplate")
        private RedisTemplate<String, String> redis;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        private ActiveTripLocationSubscriptionRegistry subscriptionRegistry;

        @MockitoSpyBean
        private SimpMessagingTemplate messagingTemplate;

        private KafkaTemplate<String, String> createProducer() {

                Map<String, Object> config = new HashMap<>();

                config.put(
                                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                                KAFKA.getBootstrapServers());

                config.put(
                                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,
                                StringSerializer.class);

                config.put(
                                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                                StringSerializer.class);

                ProducerFactory<String, String> factory = new DefaultKafkaProducerFactory<>(config);

                return new KafkaTemplate<>(factory);
        }

        private void publishCancellation(TripCancelledEvent event)
                        throws Exception {

                KafkaTemplate<String, String> producer = createProducer();

                try {
                        producer.send(
                                        TOPIC,
                                        event.tripId().toString(),
                                        objectMapper.writeValueAsString(event))
                                        .get(10, TimeUnit.SECONDS);
                } finally {
                        producer.destroy();
                        if (producer.getProducerFactory() instanceof DefaultKafkaProducerFactory<?, ?> factory) {
                                factory.destroy();
                        }
                }
        }

        private void await(BooleanSupplier condition)
                        throws InterruptedException {

                long deadline = System.nanoTime()
                                + TimeUnit.SECONDS.toNanos(15);

                while (System.nanoTime() < deadline) {

                        if (condition.getAsBoolean()) {
                                return;
                        }

                        Thread.sleep(100);
                }

                assertThat(condition.getAsBoolean())
                                .as("Expected Kafka cancellation event to be processed")
                                .isTrue();
        }

        private String processedEventKey(UUID eventId) {
                return "ridex:processed-events:trip-cancelled:" + eventId;
        }

        private String cancelledTripKey(UUID tripId) {
                return "ridex:trips:cancelled:" + tripId;
        }

        @Test
        void tripCancelledEvent_shouldStoreRedisMarkersAndRevokeSubscription()
                        throws Exception {

                // Arrange
                UUID eventId = UUID.randomUUID();
                UUID tripId = UUID.randomUUID();
                UUID riderId = UUID.randomUUID();
                UUID driverId = UUID.randomUUID();

                subscriptionRegistry.register(
                                "session-" + UUID.randomUUID(),
                                "subscription-" + UUID.randomUUID(),
                                riderId,
                                tripId,
                                driverId);

                TripCancelledEvent event = new TripCancelledEvent(
                                eventId,
                                tripId,
                                riderId,
                                driverId,
                                Instant.now());

                // Act
                publishCancellation(event);

                // Wait for actual Kafka listener processing.
                await(() -> "1".equals(redis.opsForValue()
                                .get(processedEventKey(eventId)))
                                &&
                                "1".equals(redis.opsForValue()
                                                .get(cancelledTripKey(tripId))));

                // Assert Redis idempotency marker.
                assertThat(redis.opsForValue()
                                .get(processedEventKey(eventId)))
                                .isEqualTo("1");

                // Assert cancelled trip marker.
                assertThat(redis.opsForValue()
                                .get(cancelledTripKey(tripId)))
                                .isEqualTo("1");

                // Assert rider receives revocation notification.
                verify(messagingTemplate, timeout(5000))
                                .convertAndSendToUser(
                                                eq(riderId.toString()),
                                                eq("/queue/trip-location-revoked"),
                                                argThat(message -> message instanceof RevocationMessage
                                                                && ((RevocationMessage) message)
                                                                                .tripId().equals(tripId)
                                                                && "TRIP_CANCELLED".equals(
                                                                                ((RevocationMessage) message)
                                                                                                .reason())));

                // Assert no further location updates are delivered.
                DriverLocationUpdate locationUpdate = new DriverLocationUpdate(
                                driverId,
                                12.9716,
                                77.5946,
                                Instant.now());

                subscriptionRegistry.publishLocation(
                                driverId,
                                locationUpdate);

                verify(messagingTemplate, never())
                                .convertAndSendToUser(
                                                eq(riderId.toString()),
                                                eq("/queue/trips/" + tripId
                                                                + "/drivers/" + driverId + "/location"),
                                                any());
        }

        @Test
        void tripCancelledEvent_duplicateDelivery_shouldNotNotifyTwice()
                        throws Exception {

                // Arrange
                UUID eventId = UUID.randomUUID();
                UUID tripId = UUID.randomUUID();
                UUID riderId = UUID.randomUUID();
                UUID driverId = UUID.randomUUID();

                subscriptionRegistry.register(
                                "session-" + UUID.randomUUID(),
                                "subscription-" + UUID.randomUUID(),
                                riderId,
                                tripId,
                                driverId);

                TripCancelledEvent event = new TripCancelledEvent(
                                eventId,
                                tripId,
                                riderId,
                                driverId,
                                Instant.now());

                // Act: publish the same event twice.
                publishCancellation(event);
                publishCancellation(event);

                await(() -> "1".equals(redis.opsForValue()
                                .get(processedEventKey(eventId)))
                                &&
                                "1".equals(redis.opsForValue()
                                                .get(cancelledTripKey(tripId))));

                // Wait for the consumer to finish processing the second record.
                awaitConsumerOffsetForBothMessages(tripId);

                // Assert: notification is sent only once.
                verify(messagingTemplate, org.mockito.Mockito.times(1))
                                .convertAndSendToUser(
                                                eq(riderId.toString()),
                                                eq("/queue/trip-location-revoked"),
                                                any(RevocationMessage.class));

                assertThat(redis.opsForValue()
                                .get(processedEventKey(eventId)))
                                .isEqualTo("1");
        }

        @Test
        void tripCancelledEvent_withoutDriverId_shouldStillRevokeSubscription()
                        throws Exception {

                // Arrange
                UUID eventId = UUID.randomUUID();
                UUID tripId = UUID.randomUUID();
                UUID riderId = UUID.randomUUID();

                subscriptionRegistry.register(
                                "session-" + UUID.randomUUID(),
                                "subscription-" + UUID.randomUUID(),
                                riderId,
                                tripId,
                                UUID.randomUUID());

                TripCancelledEvent event = new TripCancelledEvent(
                                eventId,
                                tripId,
                                riderId,
                                null,
                                Instant.now());

                // Act
                publishCancellation(event);

                await(() -> "1".equals(redis.opsForValue()
                                .get(processedEventKey(eventId)))
                                &&
                                "1".equals(redis.opsForValue()
                                                .get(cancelledTripKey(tripId))));

                // Assert
                verify(messagingTemplate, timeout(5000))
                                .convertAndSendToUser(
                                                eq(riderId.toString()),
                                                eq("/queue/trip-location-revoked"),
                                                any(RevocationMessage.class));
        }

        private void awaitConsumerOffsetForBothMessages(UUID tripId)
                        throws InterruptedException {

                /*
                 * The two messages have the same trip key, so they are
                 * written to the same partition.
                 *
                 * Wait until the location-service consumer commits the
                 * offset after the second message.
                 */

                long deadline = System.nanoTime()
                                + TimeUnit.SECONDS.toNanos(15);

                while (System.nanoTime() < deadline) {

                        try (AdminClient admin = AdminClient.create(
                                        Map.of(
                                                        "bootstrap.servers",
                                                        KAFKA.getBootstrapServers()))) {

                                var offsets = admin.listConsumerGroupOffsets(GROUP_ID)
                                                .partitionsToOffsetAndMetadata()
                                                .get(2, TimeUnit.SECONDS);

                                boolean committed = offsets.entrySet()
                                                .stream()
                                                .filter(entry -> entry.getKey().topic().equals(TOPIC))
                                                .anyMatch(entry -> entry.getValue().offset() >= 2);

                                if (committed) {
                                        return;
                                }

                        } catch (Exception ignored) {
                                // Consumer group may not have committed yet.
                        }

                        Thread.sleep(200);
                }

                throw new AssertionError(
                                "Location Service did not commit the cancellation messages");
        }
}
