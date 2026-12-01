package com.ridex.matching.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.ridex.matching.entity.OutboxEvent;
import com.ridex.matching.event.OutboxPublisher;
import com.ridex.matching.repository.OutboxEventRepository;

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
class MatchingOutboxKafkaIntegrationTest {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
    @Container static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl); r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword); r.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        r.add("spring.flyway.enabled", () -> true); r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
    @Autowired OutboxEventRepository repository;
    @Autowired OutboxPublisher publisher;

    @Test void driverMatchOutbox_shouldPublishToCorrectTopicWithTripKeyAndMarkPublished() throws Exception {
        UUID driverId = UUID.randomUUID(), tripId = UUID.randomUUID(), eventId = UUID.randomUUID();
        String payload = "{\"eventId\":\"" + eventId + "\",\"tripId\":\"" + tripId
                + "\",\"driverId\":\"" + driverId + "\",\"requestedAt\":\"" + Instant.now() + "\"}";
        OutboxEvent event = repository.saveAndFlush(OutboxEvent.builder().aggregateType("DRIVER_MATCH")
                .aggregateId(driverId).eventType("DRIVER_MATCH_REQUESTED").payload(payload).build());
        publisher.publishEvents();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "matching-outbox-it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(java.util.List.of("driver.match.requested"));
            var records = consumer.poll(java.time.Duration.ofSeconds(10));
            assertThat(records).isNotEmpty();
            assertThat(records.iterator().next().key()).isEqualTo(driverId.toString());
            assertThat(records.iterator().next().value()).contains(tripId.toString(), driverId.toString());
        }
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline && repository.findById(event.getId()).orElseThrow().getPublishedAt() == null)
            Thread.sleep(100);
        assertThat(repository.findById(event.getId()).orElseThrow().getPublishedAt()).isNotNull();
    }
}
