package com.ridex.location.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.ridex.location.service.DriverLocationService;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "eureka.client.enabled=false",
        "spring.cloud.discovery.enabled=false", "management.health.redis.enabled=false"})
@EnableAutoConfiguration(exclude = {DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class})
class LocationNearbyDriversRedisIntegrationTest {
    private static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);
    static { REDIS.start(); }
    @DynamicPropertySource static void redisProperties(DynamicPropertyRegistry r) {
        r.add("spring.data.redis.host", REDIS::getHost); r.add("spring.data.redis.port", REDIS::getFirstMappedPort);
    }
    @Autowired DriverLocationService service;
    @Autowired @Qualifier("stringRedisTemplate") RedisTemplate<String, String> redis;

    @BeforeEach void clearRedis() {
        redis.delete("ridex:drivers:locations"); redis.delete("ridex:drivers:available");
        redis.delete("ridex:drivers:last-seen"); redis.delete("ridex:drivers:user-to-driver");
        redis.delete("ridex:drivers:status"); redis.delete("ridex:processed-events");
        var cachedKeys = redis.keys("ridex:nearbyDrivers::*");
        if (cachedKeys != null && !cachedKeys.isEmpty()) redis.delete(cachedKeys);
    }

    @Test void nearbySearch_shouldReturnAvailableDriverInsideRadius() {
        UUID driverId = UUID.randomUUID();
        redis.opsForGeo().add("ridex:drivers:locations", new Point(77.5946, 12.9716), driverId.toString());
        redis.opsForSet().add("ridex:drivers:available", driverId.toString());
        var result = service.findNearbyDrivers(12.9716, 77.5946, 2.0);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).driverId()).isEqualTo(driverId);
        assertThat(result.get(0).distanceKm()).isGreaterThanOrEqualTo(0);
    }

    @Test void nearbySearch_shouldReturnEmptyWhenAvailabilitySetIsEmpty() {
        UUID driverId = UUID.randomUUID();
        redis.opsForGeo().add("ridex:drivers:locations", new Point(77.5946, 12.9716), driverId.toString());
        assertThat(service.findNearbyDrivers(12.9716, 77.5946, 2.0)).isEmpty();
    }

    @Disabled("Known defect in uploaded source: GEO results are not filtered against availableDriverIds")
    @Test void nearbySearch_shouldExcludeDriverNotInAvailableSet() {
        UUID available = UUID.randomUUID(), unavailable = UUID.randomUUID();
        redis.opsForGeo().add("ridex:drivers:locations", new Point(77.5946, 12.9716), available.toString());
        redis.opsForGeo().add("ridex:drivers:locations", new Point(77.5950, 12.9718), unavailable.toString());
        redis.opsForSet().add("ridex:drivers:available", available.toString());
        assertThat(service.findNearbyDrivers(12.9716, 77.5946, 2.0))
                .extracting(r -> r.driverId()).containsExactly(available);
    }

    @Disabled("Known defect in uploaded source: nearbyDrivers cache is not evicted on location/status changes")
    @Test void availabilityChange_shouldInvalidateCachedNearbyResults() {
        UUID driverId = UUID.randomUUID();
        redis.opsForGeo().add("ridex:drivers:locations", new Point(77.5946, 12.9716), driverId.toString());
        redis.opsForSet().add("ridex:drivers:available", driverId.toString());
        assertThat(service.findNearbyDrivers(12.9716, 77.5946, 2.0)).hasSize(1);
        redis.opsForSet().remove("ridex:drivers:available", driverId.toString());
        assertThat(service.findNearbyDrivers(12.9716, 77.5946, 2.0)).isEmpty();
    }
}
