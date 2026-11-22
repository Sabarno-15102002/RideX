package com.ridex.rider.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.rider.entity.OutboxEvent;
import com.ridex.rider.event.UserRegisteredEvent;
import com.ridex.rider.repository.OutboxEventRepository;
import com.ridex.rider.repository.ProcessedEventRepository;
import com.ridex.rider.repository.RiderRepository;

@SpringBootTest(properties = {
        "outbox.publisher.fixed-delay-ms=3600000",
        "eureka.client.enabled=false"
})
@Testcontainers
class UserRegisteredKafkaIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("rider_kafka_test")
                    .withUsername("test")
                    .withPassword("test");

    @Container
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379);

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    @Qualifier("outboxKafkaTemplate")
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RiderRepository riderRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void cleanState() {
        outboxEventRepository.deleteAll();
        processedEventRepository.deleteAll();
        riderRepository.deleteAll();
    }

    @Test
    void consume_shouldCreateRiderAndPersistProcessedEventAndRiderCreatedOutbox() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UserRegisteredEvent event = riderEvent(eventId, userId, "Kafka Rider", "RIDER");

        send(event);

        awaitProcessed(eventId);

        var rider = riderRepository.findByUserId(userId);
        assertTrue(rider.isPresent());
        assertEquals("Kafka Rider", rider.get().getName());
        assertTrue(processedEventRepository.existsById(eventId));

        var outboxEvents = outboxEventRepository.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();
        assertEquals(1, outboxEvents.size());
        OutboxEvent outboxEvent = outboxEvents.getFirst();
        assertEquals("RIDER", outboxEvent.getAggregateType());
        assertEquals("RIDER_CREATED", outboxEvent.getEventType());
        assertTrue(outboxEvent.getPayload().contains(userId.toString()));
        assertTrue(outboxEvent.getPayload().contains(rider.get().getId().toString()));
    }

    @Test
    void consume_shouldMarkDriverEventProcessedWithoutCreatingRider() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        send(riderEvent(eventId, userId, "Kafka Driver", "DRIVER"));

        awaitProcessed(eventId);

        assertFalse(riderRepository.existsByUserId(userId));
        assertTrue(processedEventRepository.existsById(eventId));
        assertEquals(0, outboxEventRepository.count());
    }

    @Test
    void consume_shouldIgnoreDuplicateDeliveryOfSameEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UserRegisteredEvent event = riderEvent(eventId, userId, "Duplicate Rider", "RIDER");

        send(event);
        awaitProcessed(eventId);
        send(event);

        // Wait briefly for a possible second listener invocation.
        Thread.sleep(750);

        assertEquals(1, riderRepository.count());
        assertEquals(1, processedEventRepository.count());
        assertEquals(1, outboxEventRepository.count());
    }

    @Test
    void consume_shouldNotCreateSecondRiderWhenUserAlreadyExists() throws Exception {
        UUID userId = UUID.randomUUID();

        riderRepository.saveAndFlush(
                com.ridex.rider.entity.Rider.builder()
                        .userId(userId)
                        .name("Existing Rider")
                        .build()
        );

        UUID eventId = UUID.randomUUID();
        send(riderEvent(eventId, userId, "New Name", "RIDER"));

        awaitProcessed(eventId);

        assertEquals(1, riderRepository.count());
        assertTrue(processedEventRepository.existsById(eventId));
        assertEquals(0, outboxEventRepository.count());
        assertEquals("Existing Rider", riderRepository.findByUserId(userId).orElseThrow().getName());
    }

    private UserRegisteredEvent riderEvent(UUID eventId, UUID userId, String name, String role) {
        return new UserRegisteredEvent(eventId, userId, name, role, Instant.now());
    }

    private void send(UserRegisteredEvent event) throws Exception {
        String payload = objectMapper.writeValueAsString(event);
        kafkaTemplate.send("user.registered", event.userId().toString(), payload)
                .get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    private void awaitProcessed(UUID eventId) {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            if (processedEventRepository.existsById(eventId)) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("Interrupted while waiting for Kafka consumer", e);
            }
        }
        fail("Kafka consumer did not process event " + eventId + " within timeout");
    }
}
