package com.ridex.trip.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

        private final TripCacheErrorHandler tripCacheErrorHandler;

        public CacheConfig(TripCacheErrorHandler tripCacheErrorHandler) {
                this.tripCacheErrorHandler = tripCacheErrorHandler;
        }

        @Bean
        public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory) {

                GenericJackson2JsonRedisSerializer valueSerializer = new GenericJackson2JsonRedisSerializer()
                                .configure(objectMapper -> {
                                        objectMapper.registerModule(new JavaTimeModule());
                                        objectMapper.disable(
                                                        SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
                                });

                RedisCacheConfiguration defaultCacheConfig = RedisCacheConfiguration.defaultCacheConfig()
                                .entryTtl(Duration.ofMinutes(10))
                                .disableCachingNullValues()
                                .computePrefixWith(cacheName -> "ridex:" + cacheName + "::")
                                .serializeKeysWith(
                                                RedisSerializationContext.SerializationPair
                                                                .fromSerializer(new StringRedisSerializer()))
                                .serializeValuesWith(
                                                RedisSerializationContext.SerializationPair
                                                                .fromSerializer(valueSerializer));

                Map<String, RedisCacheConfiguration> cacheConfigurations = Map.of(
                                "tripPayment",
                                defaultCacheConfig.entryTtl(Duration.ofMinutes(10)),

                                "riderIdentity",
                                defaultCacheConfig.entryTtl(Duration.ofMinutes(20))
                                                .serializeValuesWith(
                                                                RedisSerializationContext.SerializationPair
                                                                                .fromSerializer(UUID_REDIS_SERIALIZER)),

                                "tripStatus",
                                defaultCacheConfig.entryTtl(Duration.ofSeconds(30)),

                                "tripDetails",
                                defaultCacheConfig.entryTtl(Duration.ofSeconds(90)));

                return RedisCacheManager.builder(connectionFactory)
                                .cacheDefaults(defaultCacheConfig)
                                .withInitialCacheConfigurations(cacheConfigurations)
                                .transactionAware()
                                .enableStatistics()
                                .build();
        }

        @Override
        public CacheErrorHandler errorHandler() {
                return tripCacheErrorHandler;
        }

        private static final RedisSerializer<UUID> UUID_REDIS_SERIALIZER = new RedisSerializer<>() {

                @Override
                public byte[] serialize(UUID value) {
                        return value == null
                                        ? null
                                        : value.toString().getBytes(StandardCharsets.UTF_8);
                }

                @Override
                public UUID deserialize(byte[] bytes) {
                        return bytes == null
                                        ? null
                                        : UUID.fromString(
                                                        new String(bytes, StandardCharsets.UTF_8));
                }
        };
}