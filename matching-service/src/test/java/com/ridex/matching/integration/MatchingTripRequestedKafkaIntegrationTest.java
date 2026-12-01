package com.ridex.matching.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.matching.client.DriverServiceClient;
import com.ridex.matching.client.LocationServiceClient;
import com.ridex.matching.dto.response.NearbyDriverResponse;
import com.ridex.matching.entity.OutboxEvent;
import com.ridex.matching.repository.OutboxEventRepository;
import com.ridex.matching.repository.ProcessedEventRepository;
import com.ridex.matching.event.TripRequestedEvent;

import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.cloud.discovery.enabled=false",
        "spring.task.scheduling.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class MatchingTripRequestedKafkaIntegrationTest {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
    @Container static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl); r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword); r.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        r.add("spring.flyway.enabled", () -> true); r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
    @Autowired @Qualifier("outboxKafkaTemplate") KafkaTemplate<String, String> kafka;
    @Autowired ObjectMapper mapper;
    @Autowired ProcessedEventRepository processed;
    @Autowired OutboxEventRepository outbox;
    @MockitoBean LocationServiceClient locationClient;
    @MockitoBean DriverServiceClient driverClient;

    @BeforeEach void resetData() { processed.deleteAllInBatch(); outbox.deleteAllInBatch(); }

    @Test void tripRequested_shouldFindNearbyDriverReserveAndCreateMatchOutbox() throws Exception {
        UUID eventId = UUID.randomUUID(), tripId = UUID.randomUUID(), riderId = UUID.randomUUID(), driverId = UUID.randomUUID();
        when(locationClient.findNearbyDrivers(12.9716, 77.5946, 5.0))
                .thenReturn(List.of(new NearbyDriverResponse(driverId, 0.4)));
        when(driverClient.reserveDriver(driverId, tripId)).thenReturn(true);
        TripRequestedEvent event = new TripRequestedEvent(eventId, tripId, riderId,
                12.9716, 77.5946, 12.9352, 77.6245, Instant.now());

        kafka.send("trip.requested", tripId.toString(), mapper.writeValueAsString(event)).get(10, TimeUnit.SECONDS);

        await(() -> processed.existsById(eventId) && outbox.count() == 1);
        OutboxEvent match = outbox.findAll().get(0);
        assertThat(match.getEventType()).isEqualTo("DRIVER_MATCH_REQUESTED");
        assertThat(match.getPayload()).contains(tripId.toString(), driverId.toString());
    }

    @Test void tripRequested_withNoNearbyDrivers_shouldNotCreateMatchOutbox() throws Exception {
        UUID eventId = UUID.randomUUID(), tripId = UUID.randomUUID();
        when(locationClient.findNearbyDrivers(12.9716, 77.5946, 5.0)).thenReturn(List.of());
        TripRequestedEvent event = new TripRequestedEvent(eventId, tripId, UUID.randomUUID(),
                12.9716, 77.5946, 12.9352, 77.6245, Instant.now());
        kafka.send("trip.requested", tripId.toString(), mapper.writeValueAsString(event)).get(10, TimeUnit.SECONDS);
        Thread.sleep(800);
        assertThat(outbox.count()).isZero();
    }

    @Test void tripRequested_shouldTryNextDriverWhenFirstReservationIsRejected() throws Exception {
        UUID eventId = UUID.randomUUID(), tripId = UUID.randomUUID();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        when(locationClient.findNearbyDrivers(12.9716, 77.5946, 5.0)).thenReturn(List.of(
                new NearbyDriverResponse(first, 0.2), new NearbyDriverResponse(second, 0.5)));
        when(driverClient.reserveDriver(first, tripId)).thenReturn(false);
        when(driverClient.reserveDriver(second, tripId)).thenReturn(true);
        TripRequestedEvent event = new TripRequestedEvent(eventId, tripId, UUID.randomUUID(),
                12.9716, 77.5946, 12.9352, 77.6245, Instant.now());
        kafka.send("trip.requested", tripId.toString(), mapper.writeValueAsString(event)).get(10, TimeUnit.SECONDS);
        await(() -> outbox.count() == 1);
        assertThat(outbox.findAll().get(0).getPayload()).contains(second.toString());
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline && !condition.getAsBoolean()) Thread.sleep(100);
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
