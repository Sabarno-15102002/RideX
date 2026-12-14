package com.ridex.trip.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.ridex.trip.entity.OutboxEvent;
import com.ridex.trip.event.OutboxPublisher;
import com.ridex.trip.repository.OutboxEventRepository;

import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = {
                "eureka.client.enabled=false",
                "spring.cloud.discovery.enabled=false",
                "spring.task.scheduling.enabled=false",
                "ridex.services.pricing.base-url=http://localhost:8087"
})
@Testcontainers
class TripOutboxKafkaIntegrationTest {
        @Container
        static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
        @Container
        static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.0"));

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry r) {
                r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
                r.add("spring.datasource.username", POSTGRES::getUsername);
                r.add("spring.datasource.password", POSTGRES::getPassword);
                r.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
                r.add("spring.flyway.enabled", () -> true);
                r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        }

        @Autowired
        OutboxEventRepository repository;

        @Autowired
        OutboxPublisher publisher;

        @Test
        void tripRequestedOutbox_shouldPublishJsonToTripRequestedTopicAndMarkPublished() throws Exception {
                UUID tripId = UUID.randomUUID();
                UUID riderId = UUID.randomUUID();
                UUID eventId = UUID.randomUUID();
                String payload = "{\"eventId\":\"" + eventId + "\",\"tripId\":\"" + tripId
                                + "\",\"riderId\":\"" + riderId + "\",\"pickupLatitude\":12.9716"
                                + ",\"pickupLongitude\":77.5946,\"dropoffLatitude\":12.9352"
                                + ",\"dropoffLongitude\":77.6245,\"requestedAt\":\"" + Instant.now() + "\"}";
                repository.saveAndFlush(OutboxEvent.builder().id(eventId).aggregateType("TRIP")
                                .aggregateId(tripId).eventType("TRIP_REQUESTED").payload(payload).build());

                publisher.publishEvents();

                try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                                ConsumerConfig.GROUP_ID_CONFIG, "trip-outbox-it-" + UUID.randomUUID(),
                                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
                        consumer.subscribe(java.util.List.of("trip.requested"));
                        var records = consumer.poll(java.time.Duration.ofSeconds(10));
                        assertThat(records).isNotEmpty();
                        var record = records.iterator().next();
                        assertThat(record.key()).isEqualTo(tripId.toString());
                        assertThat(record.value()).contains(eventId.toString(), tripId.toString(), riderId.toString());
                }

                await(() -> repository.findById(eventId).map(e -> e.getPublishedAt() != null).orElse(false));
                assertThat(repository.findById(eventId).orElseThrow().getPublishedAt()).isNotNull();
        }

        @Test
        void tripCancelledOutbox_shouldPublishToTripCancelledTopicAndMarkPublished() throws Exception {
                UUID tripId = UUID.randomUUID();
                UUID riderId = UUID.randomUUID();
                UUID driverId = UUID.randomUUID();
                UUID eventId = UUID.randomUUID();
                Instant cancelledAt = Instant.now();

                String payload = """
                                {
                                    "eventId": "%s",
                                    "tripId": "%s",
                                    "riderId": "%s",
                                    "driverId": "%s",
                                    "cancelledAt": "%s"
                                }
                                """.formatted(
                                eventId,
                                tripId,
                                riderId,
                                driverId,
                                cancelledAt);

                repository.saveAndFlush(
                                OutboxEvent.builder()
                                                .id(eventId)
                                                .aggregateType("TRIP")
                                                .aggregateId(tripId)
                                                .eventType("TRIP_CANCELLED")
                                                .payload(payload)
                                                .build());

                publisher.publishEvents();

                try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                                ConsumerConfig.GROUP_ID_CONFIG, "trip-cancelled-it-" + UUID.randomUUID(),
                                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {

                        consumer.subscribe(java.util.List.of("trip.cancelled"));

                        var records = consumer.poll(java.time.Duration.ofSeconds(10));

                        assertThat(records).isNotEmpty();

                        var record = records.iterator().next();

                        assertThat(record.key()).isEqualTo(tripId.toString());
                        assertThat(record.value())
                                        .contains(
                                                        eventId.toString(),
                                                        tripId.toString(),
                                                        riderId.toString(),
                                                        driverId.toString(),
                                                        "cancelledAt");
                }

                await(() -> repository.findById(eventId)
                                .map(event -> event.getPublishedAt() != null)
                                .orElse(false));

                assertThat(repository.findById(eventId).orElseThrow().getPublishedAt())
                                .isNotNull();
        }

        private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (System.nanoTime() < deadline && !condition.getAsBoolean())
                        Thread.sleep(100);
                assertThat(condition.getAsBoolean()).isTrue();
        }
}
