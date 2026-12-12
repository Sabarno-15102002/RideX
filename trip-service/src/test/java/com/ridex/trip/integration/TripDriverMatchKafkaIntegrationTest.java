package com.ridex.trip.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.trip.dto.TripStatus;
import com.ridex.trip.entity.Trip;
import com.ridex.trip.event.event.DriverMatchRequestedEvent;
import com.ridex.trip.repository.ProcessedEventRepository;
import com.ridex.trip.repository.TripRepository;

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
class TripDriverMatchKafkaIntegrationTest {

        @Container
        static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

        @Container
        static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
                registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
                registry.add("spring.datasource.username", POSTGRES::getUsername);
                registry.add("spring.datasource.password", POSTGRES::getPassword);
                registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
                registry.add("spring.flyway.enabled", () -> true);
                registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        }

        @Autowired
        private TripRepository trips;

        @Autowired
        private ProcessedEventRepository processed;

        @Autowired
        private ObjectMapper mapper;

        @Autowired
        @Qualifier("outboxKafkaTemplate")
        private KafkaTemplate<String, String> kafka;

        @BeforeEach
        void clean() {
                processed.deleteAllInBatch();
                trips.deleteAllInBatch();
        }

        @Test
        void driverMatchRequested_shouldAssignDriverAndRecordProcessedEvent() throws Exception {
                UUID riderId = UUID.randomUUID();
                UUID driverId = UUID.randomUUID();
                UUID eventId = UUID.randomUUID();

                // Let Hibernate generate the UUID. Do not set id or @Version manually.
                Trip savedTrip = trips.saveAndFlush(Trip.builder()
                                .riderId(riderId)
                                .pickupLatitude(12.9716)
                                .pickupLongitude(77.5946)
                                .dropoffLatitude(12.9352)
                                .dropoffLongitude(77.6245)
                                .status(TripStatus.REQUESTED)
                                .requestedAt(Instant.now())
                                .build());

                UUID tripId = savedTrip.getId();
                assertThat(tripId).isNotNull();

                DriverMatchRequestedEvent event = new DriverMatchRequestedEvent(eventId, tripId, driverId,
                                Instant.now());

                kafka.send(
                                "driver.match.requested",
                                tripId.toString(),
                                mapper.writeValueAsString(event)).get(10, TimeUnit.SECONDS);

                await(() -> processed.existsById(eventId)
                                && trips.findById(tripId)
                                                .map(trip -> driverId.equals(trip.getDriverId()))
                                                .orElse(false));

                Trip assigned = trips.findById(tripId).orElseThrow();
                assertThat(assigned.getDriverId()).isEqualTo(driverId);
                assertThat(assigned.getStatus()).isEqualTo(TripStatus.DRIVER_ASSIGNED);
                assertThat(processed.existsById(eventId)).isTrue();
        }

        private static void await(java.util.function.BooleanSupplier condition)
                        throws InterruptedException {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);

                while (System.nanoTime() < deadline) {
                        if (condition.getAsBoolean()) {
                                return;
                        }
                        Thread.sleep(100);
                }

                assertThat(condition.getAsBoolean())
                                .as("Expected the trip service to process the driver-match event")
                                .isTrue();
        }
}
