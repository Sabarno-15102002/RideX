
package com.ridex.trip.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.trip.TripServiceApplication;
import com.ridex.trip.dto.TripStatus;
import com.ridex.trip.entity.OutboxEvent;
import com.ridex.trip.entity.Trip;
import com.ridex.trip.event.event.DriverTripCancellationRequestedEvent;
import com.ridex.trip.repository.OutboxEventRepository;
import com.ridex.trip.repository.ProcessedEventRepository;
import com.ridex.trip.repository.TripRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(classes = TripServiceApplication.class, properties = {
                "eureka.client.enabled=false",
                "spring.cloud.discovery.enabled=false",
                "spring.task.scheduling.enabled=false"
})
@Testcontainers
class DriverTripCancellationKafkaIntegrationTest {

        private static final String TOPIC = "driver.trip.cancellation.requested";

        @Container
        static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

        @Container
        static final KafkaContainer KAFKA = new KafkaContainer(
                        DockerImageName.parse("apache/kafka:3.8.0"));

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
        }

        @Autowired
        private TripRepository tripRepository;

        @Autowired
        private ProcessedEventRepository processedEventRepository;

        @Autowired
        private OutboxEventRepository outboxEventRepository;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        @Qualifier("outboxKafkaTemplate")
        private KafkaTemplate<String, String> kafkaTemplate;

        @BeforeEach
        void cleanDatabase() {
                outboxEventRepository.deleteAllInBatch();
                processedEventRepository.deleteAllInBatch();
                tripRepository.deleteAllInBatch();
        }

        @Test
        void driverCancellationKafkaEvent_shouldCancelTripAndCreateCancellationOutbox()
                        throws Exception {

                UUID riderId = UUID.randomUUID();
                UUID driverId = UUID.randomUUID();
                UUID eventId = UUID.randomUUID();

                Trip savedTrip = tripRepository.saveAndFlush(
                                Trip.builder()
                                                .riderId(riderId)
                                                .driverId(driverId)
                                                .pickupLatitude(12.9716)
                                                .pickupLongitude(77.5946)
                                                .dropoffLatitude(12.9352)
                                                .dropoffLongitude(77.6245)
                                                .status(TripStatus.DRIVER_ASSIGNED)
                                                .requestedAt(Instant.now())
                                                .build());

                UUID tripId = savedTrip.getId();

                DriverTripCancellationRequestedEvent event = new DriverTripCancellationRequestedEvent(
                                eventId,
                                tripId,
                                driverId,
                                "VEHICLE_ISSUE",
                                "Vehicle has a mechanical issue",
                                Instant.now());

                String payload = objectMapper.writeValueAsString(event);

                // Send a real Kafka message.
                kafkaTemplate.send(
                                TOPIC,
                                tripId.toString(),
                                payload).get(10, TimeUnit.SECONDS);

                // Wait until the actual Kafka consumer commits its processing.
                awaitCondition(() -> processedEventRepository.existsById(eventId));

                Trip cancelledTrip = tripRepository.findById(tripId)
                                .orElseThrow();

                assertThat(cancelledTrip.getStatus())
                                .isEqualTo(TripStatus.CANCELLED);

                assertThat(cancelledTrip.getCancelledAt()).isNotNull();

                assertThat(cancelledTrip.getCancellationDescription())
                                .isEqualTo("Vehicle has a mechanical issue");

                assertThat(processedEventRepository.existsById(eventId))
                                .isTrue();

                assertThat(outboxEventRepository.findAll())
                                .filteredOn(eventRow -> eventRow.getEventType().equals("TRIP_CANCELLED"))
                                .hasSize(1);

                OutboxEvent cancellationOutbox = outboxEventRepository.findAll().stream()
                                .filter(eventRow -> eventRow.getEventType().equals("TRIP_CANCELLED"))
                                .findFirst()
                                .orElseThrow();

                assertThat(cancellationOutbox.getAggregateId())
                                .isEqualTo(tripId);

                assertThat(cancellationOutbox.getPayload())
                                .contains(tripId.toString(), driverId.toString());
        }

        @Test
        void duplicateDriverCancellationKafkaEvent_shouldNotCreateDuplicateOutbox()
                        throws Exception {

                UUID driverId = UUID.randomUUID();
                UUID eventId = UUID.randomUUID();

                Trip savedTrip = tripRepository.saveAndFlush(
                                Trip.builder()
                                                .riderId(UUID.randomUUID())
                                                .driverId(driverId)
                                                .pickupLatitude(12.9716)
                                                .pickupLongitude(77.5946)
                                                .dropoffLatitude(12.9352)
                                                .dropoffLongitude(77.6245)
                                                .status(TripStatus.DRIVER_ASSIGNED)
                                                .requestedAt(Instant.now())
                                                .build());

                UUID tripId = savedTrip.getId();

                DriverTripCancellationRequestedEvent event = new DriverTripCancellationRequestedEvent(
                                eventId,
                                tripId,
                                driverId,
                                "VEHICLE_ISSUE",
                                "Vehicle issue",
                                Instant.now());

                String payload = objectMapper.writeValueAsString(event);

                kafkaTemplate.send(TOPIC, tripId.toString(), payload)
                                .get(10, TimeUnit.SECONDS);

                awaitCondition(() -> processedEventRepository.existsById(eventId));

                // Send the same event again.
                kafkaTemplate.send(TOPIC, tripId.toString(), payload)
                                .get(10, TimeUnit.SECONDS);

                awaitCondition(() -> processedEventRepository.existsById(eventId)
                                && outboxEventRepository.findAll().stream()
                                                .anyMatch(row -> row.getEventType().equals("TRIP_CANCELLED")));

                // Allow the second delivery to be consumed before asserting.
                Thread.sleep(1000);

                assertThat(outboxEventRepository.findAll())
                                .filteredOn(row -> row.getEventType().equals("TRIP_CANCELLED"))
                                .hasSize(1);
        }

        private void awaitCondition(BooleanSupplier condition)
                        throws InterruptedException {

                long deadline = System.nanoTime()
                                + TimeUnit.SECONDS.toNanos(20);

                while (System.nanoTime() < deadline) {
                        if (condition.getAsBoolean()) {
                                return;
                        }
                        Thread.sleep(100);
                }

                assertThat(condition.getAsBoolean())
                                .as("Kafka cancellation event should be processed")
                                .isTrue();
        }
}
