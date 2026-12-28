package com.ridex.driver.service.Impl;

import com.ridex.driver.service.utilities.OutboxEventService;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.driver.dto.request.CancelDriverTripRequest;
import com.ridex.driver.entity.Driver;
import com.ridex.driver.entity.DriverReservation;
import com.ridex.driver.event.DriverArrivedEvent;
import com.ridex.driver.event.DriverTripCancellationRequestedEvent;
import com.ridex.driver.event.DriverTripCompletedEvent;
import com.ridex.driver.event.DriverTripStartedEvent;
import com.ridex.driver.event.TripCancelledEvent;
import com.ridex.driver.event.TripCompletedEvent;
import com.ridex.driver.exception.ResourceNotFoundException;
import com.ridex.driver.exception.TripStateException;
import com.ridex.driver.repository.DriverRepository;
import com.ridex.driver.repository.ProcessedEventRepository;
import com.ridex.driver.service.DriverReservationService;
import com.ridex.driver.service.DriverService;
import com.ridex.driver.service.DriverTripService;
import com.ridex.driver.utilities.DriverStatus;
import com.ridex.driver.utilities.ReservationStatus;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DriverTripServiceImpl implements DriverTripService {

        private final OutboxEventService outboxEventService;
        private final DriverRepository driverRepository;
        private final DriverReservationService reservationService;
        private final ProcessedEventRepository processedEventRepository;
        private final DriverService driverService;

        @Override
        public void acceptTrip(UUID userId, UUID tripId) {

                Driver driver = driverRepository.findByUserId(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found"));

                reservationService.acceptReservation(
                                driver.getId(),
                                tripId);
        }

        @Override
        public void rejectTrip(UUID userId, UUID tripId) {

                Driver driver = driverRepository.findByUserId(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found"));

                reservationService.releaseReservation(
                                driver.getId(),
                                tripId);
        }

        @Override
        @Transactional
        public void cancelTrip(UUID userId, UUID tripId, CancelDriverTripRequest request) {

                Driver driver = driverRepository.findByUserId(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found"));

                DriverReservation reservation = reservationService.findDriverReservation(tripId);

                if (!reservation.getDriverId().equals(driver.getId())) {
                        throw new TripStateException(
                                        "Driver does not own this trip");
                }

                if (reservation.getStatus() != ReservationStatus.ACCEPTED) {
                        throw new TripStateException(
                                        "Only an accepted trip can be cancelled by the driver");
                }

                if (driver.getStatus() != DriverStatus.ON_TRIP) {
                        throw new TripStateException(
                                        "Driver is not assigned to an active trip");
                }

                DriverTripCancellationRequestedEvent event = new DriverTripCancellationRequestedEvent(
                                UUID.randomUUID(),
                                tripId,
                                driver.getId(),
                                request.reason(),
                                request.description(),
                                Instant.now());

                outboxEventService.saveDriverTripCancellationRequestedEvent(event);
        }

        @Override
        @Transactional
        public void arriveAtPickup(UUID userId, UUID tripId) {

                Driver driver = driverRepository.findByUserId(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found"));

                DriverReservation reservation = reservationService.findDriverReservation(tripId);

                if (!reservation.getDriverId().equals(driver.getId())) {
                        throw new TripStateException(
                                        "Driver does not own this trip");
                }

                if (reservation.getStatus() != ReservationStatus.ACCEPTED) {
                        throw new TripStateException(
                                        "Trip has not been accepted");
                }

                if (driver.getStatus() != DriverStatus.ON_TRIP) {
                        throw new TripStateException(
                                        "Driver is not currently on a trip");
                }

                Instant now = Instant.now();

                DriverArrivedEvent event = new DriverArrivedEvent(
                                UUID.randomUUID(),
                                tripId,
                                driver.getId(),
                                now);

                outboxEventService.saveDriverArrivedEvent(event);
        }

        @Override
        @Transactional
        public void startTrip(UUID userId, UUID tripId) {

                Driver driver = driverRepository.findByUserId(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found"));

                DriverReservation reservation = reservationService.findDriverReservation(tripId);

                if (!reservation.getDriverId().equals(driver.getId())) {
                        throw new TripStateException(
                                        "Driver does not own this trip");
                }

                if (reservation.getStatus() != ReservationStatus.ACCEPTED) {
                        throw new TripStateException(
                                        "Trip has not been accepted");
                }

                if (driver.getStatus() != DriverStatus.ON_TRIP) {
                        throw new TripStateException(
                                        "Driver is not on a trip");
                }

                Instant now = Instant.now();

                DriverTripStartedEvent event = new DriverTripStartedEvent(
                                UUID.randomUUID(),
                                tripId,
                                driver.getId(),
                                now);

                outboxEventService.saveDriverTripStartedEvent(event);
        }

        @Transactional
        public void completeTrip(UUID userId, UUID tripId) {

                Driver driver = driverRepository.findByUserId(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found"));

                DriverReservation reservation = reservationService.findDriverReservation(tripId);

                if (!reservation.getDriverId().equals(driver.getId())) {
                        throw new TripStateException(
                                        "Driver does not own this trip");
                }

                if (reservation.getStatus() != ReservationStatus.ACCEPTED) {
                        throw new TripStateException(
                                        "Trip has not been accepted");
                }

                if (driver.getStatus() != DriverStatus.ON_TRIP) {
                        throw new TripStateException(
                                        "Driver is not on a trip");
                }

                Instant now = Instant.now();

                DriverTripCompletedEvent event = new DriverTripCompletedEvent(
                                UUID.randomUUID(),
                                tripId,
                                driver.getId(),
                                now);

                outboxEventService.saveDriverTripCompletedEvent(event);
        }

        @Override
        @Transactional
        public void handleTripCompleted(TripCompletedEvent event) {

                if (event == null || event.eventId() == null) {
                        throw new IllegalArgumentException(
                                        "Trip completion event and eventId are required");
                }

                if (processedEventRepository.claimEvent(event.eventId()) == 0) {
                        return;
                }

                Driver driver = driverRepository.findById(event.driverId())
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found: " + event.driverId()));

                if (driver.getStatus() != DriverStatus.ON_TRIP) {
                        return;
                }

                driverService.updateStatus(
                                driver.getId(),
                                DriverStatus.AVAILABLE);
        }

        @Override
        @Transactional
        public void handleTripCancelled(TripCancelledEvent event) {

                if (event == null || event.eventId() == null || event.tripId() == null) {
                        throw new IllegalArgumentException(
                                        "Trip cancellation event, eventId and tripId are required");
                }

                // Atomic idempotency claim.
                if (processedEventRepository.claimEvent(event.eventId()) == 0) {
                        return;
                }

                if (event.driverId() != null) {
                        reservationService.releaseReservationForTripCancellation(
                                        event.driverId(),
                                        event.tripId());
                }
        }
}