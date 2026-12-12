package com.ridex.location.service.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.*;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Set;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class StaleDriverLocationCleanupTest {

    RedisTemplate<String, String> redis;
    ZSetOperations<String, String> zset;
    GeoOperations<String, String> geo;
    SetOperations<String, String> set;
    CacheManager cacheManager;
    Cache nearbyDriversCache;

    StaleDriverLocationCleanup cleanup;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setup() {
        redis = mock(RedisTemplate.class);
        zset = mock(ZSetOperations.class);
        geo = mock(GeoOperations.class);
        set = mock(SetOperations.class);
        cacheManager = mock(CacheManager.class);
        nearbyDriversCache = mock(Cache.class);

        when(redis.opsForZSet()).thenReturn(zset);
        when(redis.opsForGeo()).thenReturn(geo);
        when(redis.opsForSet()).thenReturn(set);

        when(cacheManager.getCache("nearbyDrivers"))
                .thenReturn(nearbyDriversCache);

        cleanup = new StaleDriverLocationCleanup(redis, cacheManager);

        ReflectionTestUtils.setField(cleanup, "staleAfterSeconds", 30L);
    }

    @Test
    void noStaleDriversDoesNothing() {
        when(zset.rangeByScore(
                eq("ridex:drivers:last-seen"),
                eq(0.0),
                anyDouble()))
                .thenReturn(Set.of());

        cleanup.removeStaleDrivers();

        verifyNoInteractions(geo, set, cacheManager);
    }

    @Test
    void nullStaleSetDoesNothing() {
        when(zset.rangeByScore(
                eq("ridex:drivers:last-seen"),
                eq(0.0),
                anyDouble()))
                .thenReturn(null);

        assertDoesNotThrow(() -> cleanup.removeStaleDrivers());

        verifyNoInteractions(geo, set, cacheManager);
    }

    @Test
    void removesStaleDriverFromAllIndexes() {
        String id = "driver-1";

        when(zset.rangeByScore(
                eq("ridex:drivers:last-seen"),
                eq(0.0),
                anyDouble()))
                .thenReturn(Set.of(id));

        cleanup.removeStaleDrivers();

        verify(geo).remove("ridex:drivers:locations", id);
        verify(set).remove("ridex:drivers:available", id);
        verify(zset).remove("ridex:drivers:last-seen", id);

        verify(cacheManager).getCache("nearbyDrivers");
        verify(nearbyDriversCache).clear();
    }

    @Test
    void removesEveryStaleDriver() {
        when(zset.rangeByScore(
                eq("ridex:drivers:last-seen"),
                eq(0.0),
                anyDouble()))
                .thenReturn(Set.of("d1", "d2"));

        cleanup.removeStaleDrivers();

        verify(geo, times(2))
                .remove(eq("ridex:drivers:locations"), anyString());

        verify(set, times(2))
                .remove(eq("ridex:drivers:available"), anyString());

        verify(zset, times(2))
                .remove(eq("ridex:drivers:last-seen"), anyString());

        verify(nearbyDriversCache, times(1)).clear();
    }

    @Test
    void doesNotFailWhenNearbyDriversCacheDoesNotExist() {
        when(zset.rangeByScore(
                eq("ridex:drivers:last-seen"),
                eq(0.0),
                anyDouble()))
                .thenReturn(Set.of("driver-1"));

        when(cacheManager.getCache("nearbyDrivers"))
                .thenReturn(null);

        assertDoesNotThrow(() -> cleanup.removeStaleDrivers());

        verify(geo).remove("ridex:drivers:locations", "driver-1");
        verify(set).remove("ridex:drivers:available", "driver-1");
        verify(zset).remove("ridex:drivers:last-seen", "driver-1");

        verify(cacheManager).getCache("nearbyDrivers");
    }

    @Test
    void evictsNearbyDriversCacheEvenWhenCleanupFails() {
        when(zset.rangeByScore(
                eq("ridex:drivers:last-seen"),
                eq(0.0),
                anyDouble()))
                .thenReturn(Set.of("driver-1"));

        doThrow(new RuntimeException("Redis geo removal failed"))
                .when(geo)
                .remove("ridex:drivers:locations", "driver-1");

        assertThrows(
                RuntimeException.class,
                () -> cleanup.removeStaleDrivers());

        verify(cacheManager).getCache("nearbyDrivers");
        verify(nearbyDriversCache).clear();
    }
}
