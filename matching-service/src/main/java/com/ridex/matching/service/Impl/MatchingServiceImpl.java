package com.ridex.matching.service.Impl;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.matching.client.DriverServiceClient;
import com.ridex.matching.client.LocationServiceClient;
import com.ridex.matching.config.MatchingMetrics;
import com.ridex.matching.dto.response.NearbyDriverResponse;
import com.ridex.matching.event.DriverMatchRequestedEvent;
import com.ridex.matching.event.TripRematchingEvent;
import com.ridex.matching.event.TripRequestedEvent;
import com.ridex.matching.exception.MatchingUnavailableException;
import com.ridex.matching.repository.ProcessedEventRepository;
import com.ridex.matching.service.MatchingService;
import com.ridex.matching.service.util.OutboxEventService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class MatchingServiceImpl implements MatchingService {

        private static final double DEFAULT_SEARCH_RADIUS_KM = 5.0;

        private final LocationServiceClient locationServiceClient;
        private final DriverServiceClient driverServiceClient;
        private final ProcessedEventRepository processedEventRepository;
        private final OutboxEventService outboxEventService;
        private final MatchingMetrics matchingMetrics;

        @Override
        @Transactional
        public void matchTrip(TripRequestedEvent tripEvent) {

                Instant matchingStartTime = Instant.now();

                if (!claimEvent(tripEvent.eventId())) {
                        return;
                }

                List<NearbyDriverResponse> drivers = locationServiceClient.findNearbyDrivers(
                                tripEvent.pickupLatitude(),
                                tripEvent.pickupLongitude(),
                                DEFAULT_SEARCH_RADIUS_KM);

                if (drivers.isEmpty()) {
                        throw new MatchingUnavailableException(
                                        "No nearby drivers available for trip: "
                                                        + tripEvent.tripId());
                }

                for (NearbyDriverResponse candidate : drivers) {

                        boolean reserved = driverServiceClient.reserveDriver(
                                        candidate.driverId(),
                                        tripEvent.tripId());

                        if (!reserved) {
                                matchingMetrics.recordMatchingFailure();

                                log.info(
                                                "Driver reservation rejected. Trying next candidate. "
                                                                + "tripId={}, driverId={}",
                                                tripEvent.tripId(),
                                                candidate.driverId());

                                continue;
                        }

                        publishMatchEvent(
                                        tripEvent.tripId(),
                                        candidate.driverId());

                        matchingMetrics.recordMatchingSuccess();

                        matchingMetrics.recordMatchingDuration(
                                        Instant.now().toEpochMilli()
                                                        - matchingStartTime.toEpochMilli());

                        matchingMetrics.recordMatchingAttempt();

                        log.info(
                                        "Driver matched successfully. tripId={}, driverId={}",
                                        tripEvent.tripId(),
                                        candidate.driverId());

                        return;
                }

                throw new MatchingUnavailableException(
                                "All nearby driver reservations failed for trip: "
                                                + tripEvent.tripId());
        }

        @Override
        @Transactional
        public void rematch(TripRematchingEvent event) {

                if (!claimEvent(event.eventId())) {
                        return;
                }

                List<NearbyDriverResponse> candidates = locationServiceClient.findNearbyDrivers(
                                event.pickupLatitude(),
                                event.pickupLongitude(),
                                DEFAULT_SEARCH_RADIUS_KM);

                if (candidates.isEmpty()) {
                        throw new MatchingUnavailableException(
                                        "No nearby drivers available for rematching trip: "
                                                        + event.tripId());
                }

                for (NearbyDriverResponse candidate : candidates) {

                        // Never offer the trip again to the driver who rejected it.
                        if (candidate.driverId().equals(event.rejectedDriverId())) {
                                continue;
                        }

                        boolean reserved = driverServiceClient.reserveDriver(
                                        candidate.driverId(),
                                        event.tripId());

                        if (!reserved) {
                                log.info(
                                                "Rematch reservation rejected. Trying next candidate. "
                                                                + "tripId={}, driverId={}",
                                                event.tripId(),
                                                candidate.driverId());

                                continue;
                        }

                        publishMatchEvent(
                                        event.tripId(),
                                        candidate.driverId());

                        matchingMetrics.recordMatchingAttempt();

                        log.info(
                                        "Trip rematched successfully. tripId={}, driverId={}",
                                        event.tripId(),
                                        candidate.driverId());

                        return;
                }

                throw new MatchingUnavailableException(
                                "All rematching candidates failed for trip: "
                                                + event.tripId());
        }

        private boolean claimEvent(UUID eventId) {

                Objects.requireNonNull(
                                eventId,
                                "Event ID must not be null");

                int inserted = processedEventRepository.claimEvent(eventId);

                if (inserted == 0) {
                        log.info(
                                        "Duplicate event ignored. eventId={}",
                                        eventId);

                        return false;
                }

                return true;
        }

        private void publishMatchEvent(UUID tripId, UUID driverId) {

                DriverMatchRequestedEvent matchEvent = new DriverMatchRequestedEvent(
                                UUID.randomUUID(),
                                tripId,
                                driverId,
                                Instant.now());

                outboxEventService.saveDriverMatchRequestedEvent(matchEvent);
        }
}
