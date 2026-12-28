package com.ridex.driver.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.driver.DriverServiceApplication;
import com.ridex.driver.entity.Driver;
import com.ridex.driver.entity.DriverReservation;
import com.ridex.driver.entity.OutboxEvent;
import com.ridex.driver.event.OutboxPublisher;
import com.ridex.driver.event.TripCancelledEvent;
import com.ridex.driver.repository.DriverRepository;
import com.ridex.driver.repository.DriverReservationRepository;
import com.ridex.driver.repository.OutboxEventRepository;
import com.ridex.driver.repository.ProcessedEventRepository;
import com.ridex.driver.utilities.DriverStatus;
import com.ridex.driver.utilities.ReservationStatus;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(classes = DriverServiceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = {
                "eureka.client.enabled=false",
                "spring.cloud.discovery.enabled=false",
                "spring.task.scheduling.enabled=false",
                "ridex.kafka.dlt-test.enabled=false"
})
@Testcontainers
class TripCancelledKafkaIntegrationTest {

        private static final String TOPIC = "trip.cancelled";

        @Container
        static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

        @Container
        static final KafkaContainer KAFKA = new KafkaContainer(
                        DockerImageName.parse("apache/kafka-native:3.8.0"));

        @Container
        static final GenericContainer<?> REDIS = new GenericContainer<>(
                        DockerImageName.parse("redis:7-alpine"))
                        .withExposedPorts(6379);

        @DynamicPropertySource
        static void configureProperties(DynamicPropertyRegistry registry) {

                registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
                registry.add("spring.datasource.username", POSTGRES::getUsername);
                registry.add("spring.datasource.password", POSTGRES::getPassword);

                registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
                registry.add("spring.flyway.enabled", () -> true);

                registry.add(
                                "spring.kafka.bootstrap-servers",
                                KAFKA::getBootstrapServers);

                registry.add("spring.data.redis.host", REDIS::getHost);
                registry.add(
                                "spring.data.redis.port",
                                REDIS::getFirstMappedPort);
        }

        @Autowired
        private DriverRepository driverRepository;

        @Autowired
        private DriverReservationRepository reservationRepository;

        @Autowired
        private ProcessedEventRepository processedEventRepository;

        @Autowired
        private OutboxEventRepository outboxEventRepository;

        @Autowired
        private OutboxPublisher outboxPublisher;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        @Qualifier("outboxKafkaTemplate")
        private KafkaTemplate<String, String> kafkaTemplate;

        @BeforeEach
        void setUp() throws Exception {

                outboxEventRepository.deleteAllInBatch();
                reservationRepository.deleteAllInBatch();
                processedEventRepository.deleteAllInBatch();
                driverRepository.deleteAllInBatch();

                try (AdminClient admin = AdminClient.create(
                                Map.of(
                                                "bootstrap.servers",
                                                KAFKA.getBootstrapServers()))) {

                        var topics = admin.listTopics()
                                        .names()
                                        .get(10, TimeUnit.SECONDS);

                        if (!topics.contains(TOPIC)) {
                                try {
                                        admin.createTopics(
                                                        java.util.List.of(
                                                                        new NewTopic(TOPIC, 1, (short) 1)))
                                                        .all()
                                                        .get(10, TimeUnit.SECONDS);
                                } catch (java.util.concurrent.ExecutionException exception) {
                                        if (!(exception.getCause() instanceof org.apache.kafka.common.errors.TopicExistsException)) {
                                                throw exception;
                                        }
                                }
                        }
                }
        }

        @Test
        void tripCancelledEvent_shouldReleaseAcceptedReservationAndMakeDriverAvailable()
                        throws Exception {

                // Arrange
                Driver driver = driverRepository.saveAndFlush(
                                Driver.builder()
                                                .userId(UUID.randomUUID())
                                                .name("Cancellation Integration Driver")
                                                .licenseNumber("LIC-" + UUID.randomUUID())
                                                .status(DriverStatus.ON_TRIP)
                                                .build());

                UUID tripId = UUID.randomUUID();
                UUID eventId = UUID.randomUUID();

                reservationRepository.saveAndFlush(
                                DriverReservation.builder()
                                                .driverId(driver.getId())
                                                .tripId(tripId)
                                                .status(ReservationStatus.ACCEPTED)
                                                .expiresAt(Instant.now().plusSeconds(300))
                                                .build());

                TripCancelledEvent event = new TripCancelledEvent(
                                eventId,
                                tripId,
                                UUID.randomUUID(),
                                driver.getId(),
                                Instant.now());

                // Act: publish the actual Kafka event.
                String payload = objectMapper.writeValueAsString(event);

                kafkaTemplate.send(
                                TOPIC,
                                tripId.toString(),
                                payload)
                                .get(10, TimeUnit.SECONDS);

                // Wait for the real Kafka listener to process it.
                awaitCondition(() -> processedEventRepository.existsById(eventId));

                // Assert reservation release.
                DriverReservation updatedReservation = reservationRepository.findByTripIdAndStatus(
                                tripId,
                                ReservationStatus.RELEASED)
                                .orElseThrow();

                assertThat(updatedReservation.getDriverId())
                                .isEqualTo(driver.getId());

                // Assert driver status transition.
                Driver updatedDriver = driverRepository.findById(driver.getId())
                                .orElseThrow();

                assertThat(updatedDriver.getStatus())
                                .isEqualTo(DriverStatus.AVAILABLE);

                // Assert idempotency marker.
                assertThat(processedEventRepository.existsById(eventId))
                                .isTrue();

                // The status change should also produce an outbox event.
                assertThat(outboxEventRepository.findAll())
                                .anySatisfy(outboxEvent -> {
                                        assertThat(outboxEvent.getEventType())
                                                        .isEqualTo("DRIVER_STATUS_CHANGED");
                                        assertThat(outboxEvent.getAggregateId())
                                                        .isEqualTo(driver.getId());
                                });
        }

        @Test
        void tripCancelledEvent_duplicateDelivery_shouldNotProcessAgain()
                        throws Exception {

                // Arrange
                Driver driver = driverRepository.saveAndFlush(
                                Driver.builder()
                                                .userId(UUID.randomUUID())
                                                .name("Duplicate Cancellation Driver")
                                                .licenseNumber("LIC-" + UUID.randomUUID())
                                                .status(DriverStatus.ON_TRIP)
                                                .build());

                UUID tripId = UUID.randomUUID();
                UUID eventId = UUID.randomUUID();

                reservationRepository.saveAndFlush(
                                DriverReservation.builder()
                                                .driverId(driver.getId())
                                                .tripId(tripId)
                                                .status(ReservationStatus.ACCEPTED)
                                                .expiresAt(Instant.now().plusSeconds(300))
                                                .build());

                TripCancelledEvent event = new TripCancelledEvent(
                                eventId,
                                tripId,
                                UUID.randomUUID(),
                                driver.getId(),
                                Instant.now());

                String payload = objectMapper.writeValueAsString(event);

                // First delivery.
                kafkaTemplate.send(TOPIC, tripId.toString(), payload)
                                .get(10, TimeUnit.SECONDS);

                awaitCondition(() -> processedEventRepository.existsById(eventId)
                                && reservationRepository.findByTripIdAndStatus(
                                                tripId,
                                                ReservationStatus.RELEASED).isPresent());

                long outboxCountAfterFirstDelivery = outboxEventRepository.count();

                // Second delivery with the same event ID.
                kafkaTemplate.send(TOPIC, tripId.toString(), payload)
                                .get(10, TimeUnit.SECONDS);

                // Allow the second delivery to be consumed.
                Thread.sleep(1_000);

                assertThat(processedEventRepository.existsById(eventId))
                                .isTrue();

                assertThat(reservationRepository.findByTripIdAndStatus(
                                tripId,
                                ReservationStatus.RELEASED))
                                .isPresent();

                assertThat(outboxEventRepository.count())
                                .isEqualTo(outboxCountAfterFirstDelivery);

                assertThat(driverRepository.findById(driver.getId())
                                .orElseThrow()
                                .getStatus())
                                .isEqualTo(DriverStatus.AVAILABLE);
        }

        @Test
        void driverCancellationOutbox_shouldPublishToKafkaAndMarkPublished()
                        throws Exception {

                UUID driverId = UUID.randomUUID();
                UUID tripId = UUID.randomUUID();
                UUID eventId = UUID.randomUUID();

                String payload = """
                                {
                                    "eventId": "%s",
                                    "tripId": "%s",
                                    "driverId": "%s",
                                    "reason": "VEHICLE_ISSUE",
                                    "description": "Vehicle issue",
                                    "requestedAt": "%s"
                                }
                                """.formatted(
                                eventId,
                                tripId,
                                driverId,
                                Instant.now());

                outboxEventRepository.saveAndFlush(
                                OutboxEvent.builder()
                                                .aggregateType("DRIVER")
                                                .aggregateId(driverId)
                                                .eventType("DRIVER_TRIP_CANCELLATION_REQUESTED")
                                                .payload(payload)
                                                .build());

                outboxPublisher.publishEvents();

                try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                                KAFKA.getBootstrapServers(),
                                ConsumerConfig.GROUP_ID_CONFIG,
                                "driver-cancellation-it-" + UUID.randomUUID(),
                                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                                "earliest",
                                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,
                                StringDeserializer.class,
                                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,
                                StringDeserializer.class))) {

                        consumer.subscribe(List.of(
                                        "driver.trip.cancellation.requested"));

                        var records = consumer.poll(Duration.ofSeconds(10));

                        assertThat(records).isNotEmpty();

                        var record = records.iterator().next();

                        assertThat(record.key()).isEqualTo(driverId.toString());

                        assertThat(record.value())
                                        .contains(
                                                        eventId.toString(),
                                                        tripId.toString(),
                                                        driverId.toString(),
                                                        "VEHICLE_ISSUE");
                }

                await(() -> outboxEventRepository.findAll().stream()
                                .anyMatch(event -> event.getEventType().equals(
                                                "DRIVER_TRIP_CANCELLATION_REQUESTED")
                                                && event.getPublishedAt() != null));
        }

        private void awaitCondition(BooleanSupplier condition)
                        throws InterruptedException {

                Instant deadline = Instant.now().plus(Duration.ofSeconds(15));

                while (Instant.now().isBefore(deadline)) {
                        if (condition.getAsBoolean()) {
                                return;
                        }

                        Thread.sleep(100);
                }

                assertThat(condition.getAsBoolean())
                                .as("Expected Kafka listener to process the event within 15 seconds")
                                .isTrue();
        }

        private void await(Runnable assertion) {
                long deadline = System.nanoTime()
                                + TimeUnit.SECONDS.toNanos(10);

                AssertionError lastError = null;

                while (System.nanoTime() < deadline) {
                        try {
                                assertion.run();
                                return;
                        } catch (AssertionError e) {
                                lastError = e;
                        }

                        try {
                                Thread.sleep(100);
                        } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new RuntimeException(e);
                        }
                }

                if (lastError != null) {
                        throw lastError;
                }

                throw new AssertionError("Condition was not satisfied");
        }
}
