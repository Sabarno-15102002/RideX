package com.ridex.location.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.location.event.DriverStatusChangedEvent;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = { "eureka.client.enabled=false", "spring.cloud.discovery.enabled=false",
        "management.health.redis.enabled=false" })
@EnableAutoConfiguration(exclude = { DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class })
class LocationDriverStatusKafkaIntegrationTest {
    private static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));
    private static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);
    static {
        KAFKA.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        r.add("spring.data.redis.host", REDIS::getHost);
        r.add("spring.data.redis.port", REDIS::getFirstMappedPort);
    }

    @Autowired
    @Qualifier("stringRedisTemplate")
    RedisTemplate<String, String> redis;
    @Autowired
    ObjectMapper mapper;

    @Test
    void driverStatusChangedKafkaEvent_shouldUpdateRedisIdentityStatusAndAvailability() throws Exception {
        UUID eventId = UUID.randomUUID(), driverId = UUID.randomUUID(), userId = UUID.randomUUID();
        DriverStatusChangedEvent event = new DriverStatusChangedEvent(eventId, driverId, userId, "AVAILABLE",
                java.time.Instant.now());
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        ProducerFactory<String, String> factory = new DefaultKafkaProducerFactory<>(config);
        KafkaTemplate<String, String> producer = new KafkaTemplate<>(factory);
        try {
            producer.send("driver.status.changed", driverId.toString(), mapper.writeValueAsString(event))
                    .get(10, TimeUnit.SECONDS);
        } finally {
            producer.destroy();
            if (factory instanceof DefaultKafkaProducerFactory<?, ?> defaultFactory) {
                defaultFactory.destroy();
            }
        }

        await(() -> Boolean.TRUE.equals(redis.opsForSet().isMember("ridex:processed-events", eventId.toString())));
        assertThat(redis.opsForHash().get("ridex:drivers:user-to-driver", userId.toString()).toString())
                .isEqualTo(driverId.toString());
        assertThat(redis.opsForHash().get("ridex:drivers:status", driverId.toString()).toString())
                .isEqualTo("AVAILABLE");
        assertThat(redis.opsForSet().isMember("ridex:drivers:available", driverId.toString())).isTrue();
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline && !condition.getAsBoolean())
            Thread.sleep(100);
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
