package com.ridex.auth.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.ridex.auth.entity.OutboxEvent;
import com.ridex.auth.event.OutboxPublisher;
import com.ridex.auth.repository.OutboxEventRepository;

@SpringBootTest(properties = {
        "outbox.publisher.fixed-delay-ms=3600000",
        "eureka.client.enabled=false"
})
@Testcontainers
class AuthOutboxKafkaIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("auth_kafka_test")
                    .withUsername("test")
                    .withPassword("test");

    @Container
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @BeforeEach
    void cleanDatabase() {
        outboxEventRepository.deleteAll();
    }

    @Test
    void publishEvents_shouldSendUserRegisteredPayloadToKafkaAndMarkOutboxPublished() {
        UUID userId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String payload = """
                {
                  "eventId": "%s",
                  "userId": "%s",
                  "name": "Kafka Integration Rider",
                  "role": "RIDER",
                  "registeredAt": "%s"
                }
                """.formatted(eventId, userId, Instant.now());

        OutboxEvent outboxEvent = outboxEventRepository.saveAndFlush(
                OutboxEvent.builder()
                        .aggregateType("USER")
                        .aggregateId(userId)
                        .eventType("USER_REGISTERED")
                        .payload(payload)
                        .build()
        );

        Map<String, Object> consumerProperties = new HashMap<>();
        consumerProperties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        consumerProperties.put(ConsumerConfig.GROUP_ID_CONFIG, "auth-outbox-test-" + UUID.randomUUID());
        consumerProperties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProperties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProperties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerProperties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProperties)) {
            consumer.subscribe(java.util.List.of("user.registered"));

            // Complete subscription/partition assignment before publishing.
            long assignmentDeadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (consumer.assignment().isEmpty() && System.nanoTime() < assignmentDeadline) {
                consumer.poll(Duration.ofMillis(100));
            }

            outboxPublisher.publishEvents();

            ConsumerRecord<String, String> received = null;
            long messageDeadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
            while (received == null && System.nanoTime() < messageDeadline) {
                var records = consumer.poll(Duration.ofMillis(250));
                for (ConsumerRecord<String, String> record : records) {
                    if (userId.toString().equals(record.key())) {
                        received = record;
                        break;
                    }
                }
            }

            assertNotNull(received, "Expected USER_REGISTERED event on user.registered");
            assertEquals(userId.toString(), received.key());
            assertTrue(received.value().contains(eventId.toString()));
            assertTrue(received.value().contains(userId.toString()));
            assertTrue(received.value().contains("Kafka Integration Rider"));
        }

        long publishedDeadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        OutboxEvent refreshed = null;
        while (System.nanoTime() < publishedDeadline) {
            refreshed = outboxEventRepository.findById(outboxEvent.getId()).orElseThrow();
            if (refreshed.getPublishedAt() != null) {
                break;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("Interrupted while waiting for outbox publication", e);
            }
        }

        assertNotNull(refreshed);
        assertNotNull(refreshed.getPublishedAt(), "Outbox row should be marked published after Kafka acknowledgement");
    }
}
