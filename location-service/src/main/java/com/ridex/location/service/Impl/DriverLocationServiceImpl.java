package com.ridex.location.service.Impl;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;

import com.ridex.location.dto.request.DriverLocationUpdate;
import com.ridex.location.dto.response.NearbyDriverResponse;
import com.ridex.location.event.DriverStatusChangedEvent;
import com.ridex.location.event.TripCancelledEvent;
import com.ridex.location.event.TripCompletedEvent;
import com.ridex.location.exception.IllegalOperationException;
import com.ridex.location.exception.InvalidCredentialsException;
import com.ridex.location.exception.ResourceNotFoundException;
import com.ridex.location.service.DriverLocationService;
import com.ridex.location.websocket.ActiveTripLocationSubscriptionRegistry;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class DriverLocationServiceImpl implements DriverLocationService {

        private static final String DRIVER_LOCATIONS_KEY = "ridex:drivers:locations";
        private static final String AVAILABLE_DRIVERS_KEY = "ridex:drivers:available";
        private static final String PROCESSED_EVENTS_KEY = "ridex:processed-events";
        private static final String DRIVER_LAST_SEEN_KEY = "ridex:drivers:last-seen";
        private static final String USER_TO_DRIVER_KEY = "ridex:drivers:user-to-driver";
        private static final String DRIVER_STATUS_KEY = "ridex:drivers:status";
        private static final String TRIP_COMPLETED_KEY_PREFIX = "ridex:trips:completed:";
        private static final String TRIP_COMPLETION_EVENT_KEY_PREFIX = "ridex:processed-events:trip-completed:";
        private static final Duration TRIP_COMPLETED_TTL = Duration.ofDays(30);
        private static final Duration PROCESSED_EVENT_TTL = Duration.ofDays(7);
        private static final String TRIP_CANCELLED_KEY_PREFIX = "ridex:trips:cancelled:";
        private static final String TRIP_CANCELLATION_EVENT_KEY_PREFIX = "ridex:processed-events:trip-cancelled:";

        private final RedisTemplate<String, String> redisTemplate;
        private final ActiveTripLocationSubscriptionRegistry subscriptionRegistry;

        @CacheEvict(cacheNames = "nearbyDrivers", allEntries = true)
        @Override
        public void updateDriverLocation(UUID userId, double latitude, double longitude) {

                Object driverIdValue = redisTemplate.opsForHash()
                                .get(
                                                USER_TO_DRIVER_KEY,
                                                userId.toString());

                if (driverIdValue == null) {
                        throw new InvalidCredentialsException("Driver profile not found for authenticated user");
                }

                UUID driverId = UUID.fromString(driverIdValue.toString());

                String status = getDriverStatus(driverId);

                if (!"AVAILABLE".equals(status)
                                && !"ON_TRIP".equals(status)) {

                        throw new IllegalOperationException(
                                        "Driver is not allowed to update location in status: "
                                                        + status);
                }

                Long result = redisTemplate.opsForGeo()
                                .add(
                                                DRIVER_LOCATIONS_KEY,
                                                new Point(longitude, latitude),
                                                driverId.toString());

                redisTemplate.opsForZSet().add(
                                DRIVER_LAST_SEEN_KEY,
                                driverId.toString(),
                                System.currentTimeMillis());

                log.info(
                                "Redis GEO update: driverId={}, latitude={}, longitude={}, result={}",
                                driverId,
                                latitude,
                                longitude,
                                result);

                DriverLocationUpdate locationUpdate = new DriverLocationUpdate(
                                driverId,
                                latitude,
                                longitude,
                                Instant.now());

                subscriptionRegistry.publishLocation(
                                driverId,
                                locationUpdate);
        }

        @Override
        @Cacheable(cacheNames = "nearbyDrivers", key = "#latitude + ':' + #longitude + ':' + #radiusKm", unless = "#result == null || #result.isEmpty()")
        public List<NearbyDriverResponse> findNearbyDrivers(
                        double latitude,
                        double longitude,
                        double radiusKm) {
                RedisGeoCommands.GeoSearchCommandArgs args = RedisGeoCommands.GeoSearchCommandArgs
                                .newGeoSearchArgs()
                                .includeDistance()
                                .sortAscending()
                                .limit(100);

                GeoResults<RedisGeoCommands.GeoLocation<String>> results = redisTemplate.opsForGeo().search(
                                DRIVER_LOCATIONS_KEY,
                                GeoReference.fromCoordinate(longitude, latitude),
                                new Distance(radiusKm, Metrics.KILOMETERS),
                                args);

                if (results == null) {
                        return List.of();
                }

                Set<String> availableDriverIds = redisTemplate.opsForSet()
                                .members(AVAILABLE_DRIVERS_KEY);

                if (availableDriverIds == null || availableDriverIds.isEmpty()) {
                        return List.of();
                }

                return results.getContent()
                                .stream()
                                .filter(result -> availableDriverIds.contains(
                                                result.getContent().getName()))
                                .map(result -> new NearbyDriverResponse(
                                                UUID.fromString(result.getContent().getName()),
                                                result.getDistance().getValue()))
                                .toList();
        }

        @CacheEvict(cacheNames = "nearbyDrivers", allEntries = true)
        @Override
        public void updateDriverAvailability(DriverStatusChangedEvent event) {
                Boolean alreadyProcessed = redisTemplate.opsForSet().isMember(PROCESSED_EVENTS_KEY,
                                event.eventId().toString());

                if (Boolean.TRUE.equals(alreadyProcessed)) {
                        return;
                }

                boolean available = "AVAILABLE".equals(event.status());
                if (available) {
                        redisTemplate.opsForSet()
                                        .add(AVAILABLE_DRIVERS_KEY, event.driverId().toString());

                        log.info("Driver marked AVAILABLE in Redis: driverId={}", event.driverId());
                } else {
                        redisTemplate.opsForSet()
                                        .remove(AVAILABLE_DRIVERS_KEY, event.driverId().toString());

                        log.info("Driver removed from AVAILABLE set: driverId={}", event.driverId());
                }
                redisTemplate.opsForSet().add(PROCESSED_EVENTS_KEY, event.eventId().toString());
                log.info("Event processed: eventId={}", event.eventId());
        }

        @Override
        public void updateDriverIdentity(UUID userId, UUID driverId) {
                redisTemplate.opsForHash().put(
                                USER_TO_DRIVER_KEY,
                                userId.toString(),
                                driverId.toString());

                log.info(
                                "Updated user-to-driver mapping: userId={}, driverId={}",
                                userId,
                                driverId);
        }

        @Override
        public void updateDriverStatus(
                        UUID driverId,
                        String status) {
                redisTemplate.opsForHash().put(
                                DRIVER_STATUS_KEY,
                                driverId.toString(),
                                status);

                log.info(
                                "Updated driver status in Redis: driverId={}, status={}",
                                driverId,
                                status);
        }

        private String getDriverStatus(UUID driverId) {
                Object status = redisTemplate.opsForHash()
                                .get(
                                                DRIVER_STATUS_KEY,
                                                driverId.toString());

                if (status == null) {
                        throw new ResourceNotFoundException(
                                        "Driver status not available");
                }

                return status.toString();
        }

        @Override
        public void handleTripCompleted(TripCompletedEvent event) {

                if (event == null
                                || event.eventId() == null
                                || event.tripId() == null) {

                        throw new IllegalArgumentException(
                                        "Trip completion event, eventId and tripId must not be null");
                }

                String processedEventKey = TRIP_COMPLETION_EVENT_KEY_PREFIX + event.eventId();

                String completedTripKey = TRIP_COMPLETED_KEY_PREFIX + event.tripId();

                ValueOperations<String, String> valueOperations = redisTemplate.opsForValue();

                if ("1".equals(valueOperations.get(processedEventKey))
                                || "1".equals(valueOperations.get(completedTripKey))) {

                        log.info(
                                        "Ignoring already processed trip completion: tripId={}, eventId={}",
                                        event.tripId(),
                                        event.eventId());

                        return;
                }

                /*
                 * Revoke subscriptions before marking the event processed.
                 *
                 * If the application crashes before revocation, Kafka redelivery
                 * can retry the operation.
                 *
                 * Repeated revocation is safe because the registry operation
                 * is idempotent.
                 */
                subscriptionRegistry.revokeTrip(
                                event.tripId(),
                                "TRIP_COMPLETED");

                valueOperations.set(
                                completedTripKey,
                                "1",
                                TRIP_COMPLETED_TTL);

                valueOperations.set(
                                processedEventKey,
                                "1",
                                PROCESSED_EVENT_TTL);

                log.info(
                                "Trip completion processed and location access revoked: tripId={}, eventId={}",
                                event.tripId(),
                                event.eventId());
        }

        @Override
        public void handleTripCancelled(TripCancelledEvent event) {

                if (event == null
                                || event.eventId() == null
                                || event.tripId() == null) {

                        throw new IllegalArgumentException(
                                        "Trip cancellation event, eventId and tripId must not be null");
                }

                String processedEventKey = TRIP_CANCELLATION_EVENT_KEY_PREFIX + event.eventId();

                String cancelledTripKey = TRIP_CANCELLED_KEY_PREFIX + event.tripId();

                ValueOperations<String, String> valueOperations = redisTemplate.opsForValue();

                Boolean claimed = valueOperations.setIfAbsent(
                                processedEventKey,
                                "1",
                                PROCESSED_EVENT_TTL);

                if (Boolean.FALSE.equals(claimed)) {
                        log.info(
                                        "Ignoring duplicate trip cancellation event: eventId={}, tripId={}",
                                        event.eventId(),
                                        event.tripId());
                        return;
                }

                if (claimed == null) {
                        throw new IllegalStateException(
                                        "Could not claim trip cancellation event: " + event.eventId());
                }

                try {

                        // Stop all future location delivery for this trip.
                        subscriptionRegistry.revokeTrip(
                                        event.tripId(),
                                        "TRIP_CANCELLED");

                        // Record the cancelled trip for additional access checks.
                        valueOperations.set(
                                        cancelledTripKey,
                                        "1",
                                        TRIP_COMPLETED_TTL);

                        log.info(
                                        "Trip cancellation processed and location access revoked: tripId={}, eventId={}",
                                        event.tripId(),
                                        event.eventId());

                } catch (RuntimeException exception) {

                        // Allow Kafka redelivery if processing fails.
                        try {
                                redisTemplate.delete(processedEventKey);
                        } catch (RuntimeException cleanupException) {
                                exception.addSuppressed(cleanupException);
                        }

                        throw exception;
                }
        }
}