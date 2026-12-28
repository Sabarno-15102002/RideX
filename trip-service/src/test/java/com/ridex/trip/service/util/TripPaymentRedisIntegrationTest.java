package com.ridex.trip.service.util;

import com.ridex.trip.config.CacheConfig;
import com.ridex.trip.config.FailFastTripCacheErrorHandler;
import com.ridex.trip.config.TripCacheErrorHandler;
import com.ridex.trip.dto.PaymentStatus;
import com.ridex.trip.dto.response.TripPaymentResponse;
import com.ridex.trip.entity.TripPayment;
import com.ridex.trip.event.event.PaymentCreatedEvent;
import com.ridex.trip.event.event.PaymentFailedEvent;
import com.ridex.trip.event.event.PaymentRefundedEvent;
import com.ridex.trip.event.event.PaymentSucceededEvent;
import com.ridex.trip.exception.IllegalOperationException;
import com.ridex.trip.repository.TripPaymentRepository;
import com.ridex.trip.service.TripPaymentProjection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceAccessMode;
import org.junit.jupiter.api.parallel.ResourceLock;

import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.CacheInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(
        classes = TripPaymentRedisIntegrationTest.TestConfig.class
)
@Testcontainers
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(
        value = "RIDEX_REDIS_INTEGRATION_TESTS",
        mode = ResourceAccessMode.READ_WRITE
)
class TripPaymentRedisIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(
                    DockerImageName.parse("redis:7.4-alpine")
            ).withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("test.redis.host", REDIS::getHost);
        registry.add(
                "test.redis.port",
                () -> REDIS.getMappedPort(6379)
        );
    }

    @Configuration
    @Import(CacheConfig.class)
    static class TestConfig {

        @Bean
        RedisConnectionFactory redisConnectionFactory(
                org.springframework.core.env.Environment environment
        ) {
            return new LettuceConnectionFactory(
                    environment.getProperty("test.redis.host"),
                    environment.getProperty(
                            "test.redis.port",
                            Integer.class
                    )
            );
        }

        @Bean
        TripPaymentRepository tripPaymentRepository() {
            return mock(TripPaymentRepository.class);
        }

        @Bean
        TripPaymentQueryService tripPaymentQueryService(
                TripPaymentRepository repository
        ) {
            return new TripPaymentQueryService(repository);
        }

        @Bean
        TripPaymentProjection tripPaymentProjection(
                TripPaymentRepository repository
        ) {
            return new TripPaymentProjection(repository);
        }

        @Bean
        TripCacheErrorHandler tripCacheErrorHandler() {
            return new TripCacheErrorHandler() {

                private final FailFastTripCacheErrorHandler delegate =
                        new FailFastTripCacheErrorHandler();

                @Override
                public void handleCacheGetError(
                        RuntimeException exception,
                        Cache cache,
                        Object key
                ) {
                    delegate.handleCacheGetError(
                            exception,
                            cache,
                            key
                    );
                }

                @Override
                public void handleCachePutError(
                        RuntimeException exception,
                        Cache cache,
                        Object key,
                        Object value
                ) {
                    delegate.handleCachePutError(
                            exception,
                            cache,
                            key,
                            value
                    );
                }

                @Override
                public void handleCacheEvictError(
                        RuntimeException exception,
                        Cache cache,
                        Object key
                ) {
                    delegate.handleCacheEvictError(
                            exception,
                            cache,
                            key
                    );
                }

                @Override
                public void handleCacheClearError(
                        RuntimeException exception,
                        Cache cache
                ) {
                    delegate.handleCacheClearError(
                            exception,
                            cache
                    );
                }
            };
        }
    }

    @Autowired
    private TripPaymentQueryService paymentQueryService;

    @Autowired
    private TripPaymentRepository repository;

    @Autowired
    private TripPaymentProjection paymentProjection;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private RedisConnectionFactory redisConnectionFactory;

    private UUID tripId;
    private UUID riderId;
    private UUID paymentId;

    private TripPayment payment;

    @BeforeEach
    void setUp() {

        Cache cache = cacheManager.getCache("tripPayment");

        assertNotNull(
                cache,
                "tripPayment cache must exist"
        );

        try (var connection = redisConnectionFactory.getConnection()) {
            assertNotNull(
                    connection.ping(),
                    "Redis must be reachable before tests"
            );
        }

        cache.clear();

        reset(repository);

        tripId = UUID.randomUUID();
        riderId = UUID.randomUUID();
        paymentId = UUID.randomUUID();

        payment = new TripPayment(
                tripId,
                paymentId,
                riderId,
                new BigDecimal("250.00"),
                "INR",
                PaymentStatus.SUCCESS,
                Instant.now()
        );

        when(repository.findById(tripId))
                .thenReturn(Optional.of(payment));
    }

    // ---------------------------------------------------------
    // Redis connectivity
    // ---------------------------------------------------------

    @Test
    void redis_shouldBeReachableBeforeCacheTests() {

        try (var connection = redisConnectionFactory.getConnection()) {

            assertNotNull(
                    connection.ping(),
                    "Redis PING should succeed"
            );
        }
    }

    // ---------------------------------------------------------
    // Cache population and retrieval
    // ---------------------------------------------------------

    @Test
    void getPaymentForTrip_shouldFetchFromRepositoryOnCacheMiss() {

        var response = paymentQueryService.getPaymentForTrip(
                tripId,
                riderId
        );

        assertNotNull(response);
        assertEquals(tripId, response.tripId());
        assertEquals(paymentId, response.paymentId());
        assertEquals(PaymentStatus.SUCCESS, response.status());

        verify(repository, times(1)).findById(tripId);
    }

    @Test
    void getPaymentForTrip_shouldReturnCachedResponseOnCacheHit() {

        assertTrue(
                AopUtils.isAopProxy(paymentQueryService),
                "Payment query service must be proxied for caching"
        );

        assertCacheInterceptorPresent(paymentQueryService);

        var first = paymentQueryService.getPaymentForTrip(
                tripId,
                riderId
        );

        Cache cache = cacheManager.getCache("tripPayment");

        assertNotNull(
                cache,
                "tripPayment cache must exist"
        );

        assertRedisKeyExists(
                "Cache population",
                cacheKey()
        );

        assertNotNull(
                cache.get(cacheKey()),
                "First query should populate Redis cache"
        );

        var second = paymentQueryService.getPaymentForTrip(
                tripId,
                riderId
        );

        assertEquals(first, second);

        verify(repository, times(1)).findById(tripId);
    }

    @Test
    void getPaymentForTrip_shouldNotShareCacheBetweenDifferentRiders() {

        var legitimateResponse =
                paymentQueryService.getPaymentForTrip(
                        tripId,
                        riderId
                );

        assertNotNull(legitimateResponse);

        UUID anotherRiderId = UUID.randomUUID();

        assertThrows(
                IllegalOperationException.class,
                () -> paymentQueryService.getPaymentForTrip(
                        tripId,
                        anotherRiderId
                )
        );

        verify(repository, times(2)).findById(tripId);
    }

    @Test
    void getPaymentForTrip_shouldNotCacheUnauthorizedResponse() {

        UUID unauthorizedRiderId = UUID.randomUUID();

        assertThrows(
                IllegalOperationException.class,
                () -> paymentQueryService.getPaymentForTrip(
                        tripId,
                        unauthorizedRiderId
                )
        );

        assertThrows(
                IllegalOperationException.class,
                () -> paymentQueryService.getPaymentForTrip(
                        tripId,
                        unauthorizedRiderId
                )
        );

        verify(repository, times(2)).findById(tripId);
    }

    // ---------------------------------------------------------
    // Payment creation cache eviction
    // ---------------------------------------------------------

    @Test
    void createPaymentForTrip_shouldEvictExistingCache() {

        seedCachedPayment(PaymentStatus.SUCCESS);

        Instant createdAt = Instant.now();

        TripPayment newPayment = new TripPayment(
                tripId,
                UUID.randomUUID(),
                riderId,
                new BigDecimal("300.00"),
                "INR",
                PaymentStatus.PENDING,
                createdAt
        );

        when(repository.findById(tripId))
                .thenReturn(Optional.of(newPayment));

        assertCacheInterceptorPresent(paymentQueryService);

        paymentQueryService.createPaymentForTrip(
                new PaymentCreatedEvent(
                        UUID.randomUUID(),
                        newPayment.getPaymentId(),
                        tripId,
                        riderId,
                        newPayment.getAmount(),
                        newPayment.getCurrency(),
                        createdAt
                )
        );

        assertRedisKeyAbsent(
                "Payment creation eviction",
                cacheKey()
        );

        var refreshed = paymentQueryService.getPaymentForTrip(
                tripId,
                riderId
        );

        assertEquals(PaymentStatus.PENDING, refreshed.status());
        assertEquals(
                new BigDecimal("300.00"),
                refreshed.amount()
        );

        verify(repository, times(1)).findById(tripId);
        verify(repository, times(1)).save(any(TripPayment.class));
    }

    // ---------------------------------------------------------
    // Successful payment projection cache eviction
    // ---------------------------------------------------------

    @Test
    void projectPaymentSucceeded_shouldEvictExistingCache() {

        TripPayment pendingPayment = new TripPayment(
                tripId,
                paymentId,
                riderId,
                new BigDecimal("250.00"),
                "INR",
                PaymentStatus.PENDING,
                Instant.now()
        );

        when(repository.findById(tripId))
                .thenReturn(Optional.of(pendingPayment));

        seedCachedPayment(PaymentStatus.PENDING);

        Instant paidAt = Instant.now();

        assertTrue(
                AopUtils.isAopProxy(paymentProjection),
                "Payment projection must be proxied"
        );

        assertCacheInterceptorPresent(paymentProjection);

        paymentProjection.project(
                new PaymentSucceededEvent(
                        UUID.randomUUID(),
                        paymentId,
                        tripId,
                        riderId,
                        new BigDecimal("250.00"),
                        "INR",
                        paidAt
                )
        );

        assertRedisKeyAbsent(
                "Successful payment projection eviction",
                cacheKey()
        );

        var refreshed = paymentQueryService.getPaymentForTrip(
                tripId,
                riderId
        );

        assertEquals(PaymentStatus.SUCCESS, refreshed.status());
        assertEquals(paidAt, refreshed.paidAt());

        verify(repository, times(2)).findById(tripId);
        verify(repository, times(1)).save(any(TripPayment.class));
    }

    // ---------------------------------------------------------
    // Failed payment projection cache eviction
    // ---------------------------------------------------------

    @Test
    void projectPaymentFailed_shouldEvictExistingCache() {

        TripPayment pendingPayment = new TripPayment(
                tripId,
                paymentId,
                riderId,
                new BigDecimal("250.00"),
                "INR",
                PaymentStatus.PENDING,
                Instant.now()
        );

        when(repository.findById(tripId))
                .thenReturn(Optional.of(pendingPayment));

        seedCachedPayment(PaymentStatus.PENDING);

        Instant failedAt = Instant.now();

        assertTrue(
                AopUtils.isAopProxy(paymentProjection),
                "Payment projection must be proxied"
        );

        assertCacheInterceptorPresent(paymentProjection);

        paymentProjection.project(
                new PaymentFailedEvent(
                        UUID.randomUUID(),
                        paymentId,
                        tripId,
                        riderId,
                        new BigDecimal("250.00"),
                        "INR",
                        failedAt
                )
        );

        assertRedisKeyAbsent(
                "Failed payment projection eviction",
                cacheKey()
        );

        var refreshed = paymentQueryService.getPaymentForTrip(
                tripId,
                riderId
        );

        assertEquals(PaymentStatus.FAILED, refreshed.status());

        verify(repository, times(2)).findById(tripId);
        verify(repository, times(1)).save(any(TripPayment.class));
    }

    // ---------------------------------------------------------
    // Refunded payment projection cache eviction
    // ---------------------------------------------------------

    @Test
    void projectPaymentRefunded_shouldEvictExistingCache() {

        TripPayment successfulPayment = new TripPayment(
                tripId,
                paymentId,
                riderId,
                new BigDecimal("250.00"),
                "INR",
                PaymentStatus.SUCCESS,
                Instant.now()
        );

        when(repository.findById(tripId))
                .thenReturn(Optional.of(successfulPayment));

        seedCachedPayment(PaymentStatus.SUCCESS);

        Instant refundedAt = Instant.now();

        assertTrue(
                AopUtils.isAopProxy(paymentProjection),
                "Payment projection must be proxied"
        );

        assertCacheInterceptorPresent(paymentProjection);

        paymentProjection.project(
                new PaymentRefundedEvent(
                        UUID.randomUUID(),
                        paymentId,
                        tripId,
                        riderId,
                        new BigDecimal("250.00"),
                        "INR",
                        refundedAt
                )
        );

        assertRedisKeyAbsent(
                "Refunded payment projection eviction",
                cacheKey()
        );

        var refreshed = paymentQueryService.getPaymentForTrip(
                tripId,
                riderId
        );

        assertEquals(PaymentStatus.REFUNDED, refreshed.status());
        assertEquals(refundedAt, refreshed.refundedAt());

        verify(repository, times(2)).findById(tripId);
        verify(repository, times(1)).save(any(TripPayment.class));
    }

    // ---------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------

    private String cacheKey() {
        return tripId + ":" + riderId;
    }

    private String redisKey(String key) {
        return "ridex:tripPayment::" + key;
    }

    /**
     * Seeds the Redis cache directly.
     *
     * This deliberately avoids depending on @Cacheable,
     * because eviction tests should independently test @CacheEvict.
     */
    private void seedCachedPayment(PaymentStatus status) {

        Cache cache = cacheManager.getCache("tripPayment");

        assertNotNull(
                cache,
                "tripPayment cache must exist"
        );

        TripPaymentResponse cachedResponse =
                new TripPaymentResponse(
                        tripId,
                        paymentId,
                        new BigDecimal("250.00"),
                        "INR",
                        status,
                        null,
                        null
                );

        cache.put(cacheKey(), cachedResponse);

        assertRedisKeyExists(
                "Cache seeding",
                cacheKey()
        );

        assertNotNull(
                cache.get(cacheKey()),
                "Spring cache should retrieve the seeded value"
        );
    }

    /**
     * Checks the actual Redis key, bypassing Spring Cache.
     */
    private void assertRedisKeyExists(
            String operation,
            String key
    ) {

        String expectedRedisKey = redisKey(key);

        try (var connection = redisConnectionFactory.getConnection()) {

            byte[] rawValue = connection.stringCommands().get(
                    expectedRedisKey.getBytes(
                            StandardCharsets.UTF_8
                    )
            );

            Cache.ValueWrapper cachedValue =
                    cacheManager.getCache("tripPayment").get(key);

            if (rawValue == null || cachedValue == null) {

                System.err.println(
                        "========== REDIS CACHE DIAGNOSTICS =========="
                );

                System.err.println("Operation: " + operation);
                System.err.println("Expected Redis key: " + expectedRedisKey);
                System.err.println("Redis PING: " + connection.ping());
                System.err.println(
                        "Raw Redis value exists: " + (rawValue != null)
                );
                System.err.println(
                        "Spring cache value exists: " + (cachedValue != null)
                );

                var matchingKeys = connection.keyCommands().keys(
                        "ridex:tripPayment::*".getBytes(
                                StandardCharsets.UTF_8
                        )
                );

                System.err.println("Matching Redis keys: " + matchingKeys);

                System.err.println(
                        "=============================================="
                );
            }

            assertNotNull(
                    rawValue,
                    operation + ": Redis did not persist expected key "
                            + expectedRedisKey
            );

            assertNotNull(
                    cachedValue,
                    operation + ": Spring Cache could not retrieve key "
                            + expectedRedisKey
            );
        }
    }

    /**
     * Checks that the key is absent both through Redis and Spring Cache.
     */
    private void assertRedisKeyAbsent(
            String operation,
            String key
    ) {

        String expectedRedisKey = redisKey(key);

        try (var connection = redisConnectionFactory.getConnection()) {

            byte[] rawValue = connection.stringCommands().get(
                    expectedRedisKey.getBytes(
                            StandardCharsets.UTF_8
                    )
            );

            Cache.ValueWrapper cachedValue =
                    cacheManager.getCache("tripPayment").get(key);

            if (rawValue != null || cachedValue != null) {

                System.err.println(
                        "========== REDIS EVICTION DIAGNOSTICS =========="
                );

                System.err.println("Operation: " + operation);
                System.err.println("Expected Redis key: " + expectedRedisKey);
                System.err.println(
                        "Raw Redis value exists: " + (rawValue != null)
                );
                System.err.println(
                        "Spring cache value exists: " + (cachedValue != null)
                );

                System.err.println(
                        "================================================"
                );
            }

            assertNull(
                    rawValue,
                    operation + ": Redis key was not deleted: "
                            + expectedRedisKey
            );

            assertNull(
                    cachedValue,
                    operation + ": Spring cache entry was not evicted"
            );
        }
    }

    /**
     * Confirms that the Spring cache interceptor is attached
     * to the actual service proxy.
     */
    private void assertCacheInterceptorPresent(Object service) {

        assertTrue(
                AopUtils.isAopProxy(service),
                "Service must be an AOP proxy"
        );

        assertTrue(
                service instanceof Advised,
                "Service proxy must expose its advisors"
        );

        Advised advised = (Advised) service;

        boolean cacheInterceptorPresent =
                Arrays.stream(advised.getAdvisors())
                        .anyMatch(advisor ->
                                advisor.getAdvice()
                                        instanceof CacheInterceptor
                        );

        assertTrue(
                cacheInterceptorPresent,
                "Spring CacheInterceptor must be attached to the service proxy"
        );
    }
}
