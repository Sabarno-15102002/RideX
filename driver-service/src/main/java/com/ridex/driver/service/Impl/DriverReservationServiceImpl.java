package com.ridex.driver.service.Impl;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.driver.entity.Driver;
import com.ridex.driver.entity.DriverReservation;
import com.ridex.driver.event.DriverRideAcceptedEvent;
import com.ridex.driver.event.DriverRideExpiredEvent;
import com.ridex.driver.event.DriverRideRejectedEvent;
import com.ridex.driver.exception.ResourceNotFoundException;
import com.ridex.driver.repository.DriverRepository;
import com.ridex.driver.repository.DriverReservationRepository;
import com.ridex.driver.service.DriverReservationService;
import com.ridex.driver.service.DriverService;
import com.ridex.driver.service.utilities.OutboxEventService;
import com.ridex.driver.utilities.DriverStatus;
import com.ridex.driver.utilities.ReservationStatus;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class DriverReservationServiceImpl implements DriverReservationService {

        private static final Duration RESERVATION_DURATION = Duration.ofSeconds(15);

        private final DriverRepository driverRepository;
        private final DriverReservationRepository reservationRepository;
        private final OutboxEventService outboxEventService;
        private final DriverService driverService;

        @Override
        @Transactional
        public boolean reserveDriver(UUID driverId, UUID tripId) {

                // Idempotency: if this trip already has an active reservation,
                // return true only when it belongs to this driver.
                Optional<DriverReservation> existingReservation = reservationRepository.findByTripIdAndStatus(
                                tripId,
                                ReservationStatus.ACTIVE);

                if (existingReservation.isPresent()) {
                        return existingReservation.get()
                                        .getDriverId()
                                        .equals(driverId);
                }

                Driver driver = driverRepository.findById(driverId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found: " + driverId));

                if (driver.getStatus() != DriverStatus.AVAILABLE) {
                        return false;
                }

                Instant now = Instant.now();
                Instant expiresAt = now.plus(RESERVATION_DURATION);

                int inserted = reservationRepository.tryCreateActiveReservation(
                                UUID.randomUUID(),
                                driverId,
                                tripId,
                                expiresAt);

                if (inserted == 1) {
                        log.info(
                                        "Driver reserved successfully: driverId={}, tripId={}",
                                        driverId,
                                        tripId);

                        return true;
                }

                // A concurrent request won the reservation race.
                // Re-read the active reservation to handle the same-driver retry.
                Optional<DriverReservation> winner = reservationRepository.findByTripIdAndStatus(
                                tripId,
                                ReservationStatus.ACTIVE);

                if (winner.isPresent()
                                && winner.get().getDriverId().equals(driverId)) {
                        return true;
                }

                log.info(
                                "Reservation conflict: driverId={}, tripId={}",
                                driverId,
                                tripId);

                return false;
        }

        @Override
        @Transactional(noRollbackFor = ResourceNotFoundException.class)
        public void acceptReservation(UUID driverId, UUID tripId) {

                DriverReservation reservation = reservationRepository
                                .findByTripIdAndStatusForUpdate(
                                                tripId,
                                                ReservationStatus.ACTIVE)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Active reservation not found"));

                // 1. Verify ownership
                if (!reservation.getDriverId().equals(driverId)) {
                        throw new ResourceNotFoundException(
                                        "Driver does not own this reservation");
                }

                // 2. Verify reservation hasn't expired
                Instant now = Instant.now();

                if (reservation.getExpiresAt().isBefore(now)) {
                        reservation.setStatus(ReservationStatus.EXPIRED);
                        reservation.setUpdatedAt(now);

                        reservationRepository.save(reservation);

                        throw new ResourceNotFoundException(
                                        "Reservation has expired");
                }

                // 3. Load driver
                Driver driver = driverRepository.findById(driverId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver not found"));

                // 4. Verify driver is still AVAILABLE
                if (driver.getStatus() != DriverStatus.AVAILABLE) {
                        throw new ResourceNotFoundException(
                                        "Driver is no longer available");
                }

                // 5. Accept reservation
                reservation.setStatus(ReservationStatus.ACCEPTED);
                reservation.setUpdatedAt(now);

                // 6. Move driver to ON_TRIP
                driver.setStatus(DriverStatus.ON_TRIP);
                driver.setUpdatedAt(now);

                // 7. Persist both in the same transaction
                reservationRepository.save(reservation);
                driverRepository.save(driver);

                DriverRideAcceptedEvent event = new DriverRideAcceptedEvent(
                                UUID.randomUUID(),
                                tripId,
                                driverId,
                                Instant.now());

                outboxEventService.saveDriverRideAcceptedEvent(event);
        }

        @Override
        @Transactional
        public void releaseReservation(UUID driverId, UUID tripId) {

                DriverReservation reservation = reservationRepository
                                .findByTripIdAndStatusForUpdate(
                                                tripId,
                                                ReservationStatus.ACTIVE)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Active reservation not found"));

                if (!reservation.getDriverId().equals(driverId)) {
                        throw new ResourceNotFoundException(
                                        "Driver does not own this reservation");
                }

                Instant now = Instant.now();

                reservation.setStatus(ReservationStatus.RELEASED);
                reservation.setUpdatedAt(now);

                reservationRepository.save(reservation);

                DriverRideRejectedEvent event = new DriverRideRejectedEvent(
                                UUID.randomUUID(),
                                tripId,
                                driverId,
                                now);

                outboxEventService.saveDriverRideRejectedEvent(event);
        }

        @Override
        @Transactional
        public void expireReservations() {

                Instant now = Instant.now();

                List<DriverReservation> reservations = reservationRepository.findExpiredReservationsForUpdate(
                                ReservationStatus.ACTIVE,
                                now,
                                PageRequest.of(0, 100));

                for (DriverReservation reservation : reservations) {

                        reservation.setStatus(ReservationStatus.EXPIRED);
                        reservation.setUpdatedAt(now);

                        reservationRepository.save(reservation);

                        log.info(
                                        "Expired driver reservation: reservationId={}, tripId={}, driverId={}",
                                        reservation.getId(),
                                        reservation.getTripId(),
                                        reservation.getDriverId());

                        DriverRideExpiredEvent event = new DriverRideExpiredEvent(
                                        UUID.randomUUID(),
                                        reservation.getTripId(),
                                        reservation.getDriverId(),
                                        now);

                        outboxEventService.saveDriverRideExpiredEvent(event);

                }
        }

        @Override
        public DriverReservation findDriverReservation(UUID tripId) {
                return reservationRepository
                                .findFirstByTripIdOrderByCreatedAtDescIdDesc(tripId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Reservation not found"));
        }

        @Override
        @Transactional
        public void releaseReservationForTripCancellation(
                        UUID driverId,
                        UUID tripId) {

                List<DriverReservation> reservations = reservationRepository.findByTripIdAndStatusesForUpdate(
                                tripId,
                                List.of(
                                                ReservationStatus.ACTIVE,
                                                ReservationStatus.ACCEPTED));

                // No active or accepted reservation means this event has
                // nothing left to release. This also makes retries safe.
                if (reservations.isEmpty()) {
                        return;
                }

                DriverReservation reservation = reservations.get(0);

                if (!reservation.getDriverId().equals(driverId)) {
                        throw new IllegalStateException(
                                        "Cancellation driver does not own the current reservation");
                }

                ReservationStatus previousStatus = reservation.getStatus();

                Instant now = Instant.now();

                reservation.setStatus(ReservationStatus.RELEASED);
                reservation.setUpdatedAt(now);

                reservationRepository.save(reservation);

                // An accepted reservation means the driver was moved to ON_TRIP.
                // Return them to AVAILABLE when cancellation happens before trip start.
                if (previousStatus == ReservationStatus.ACCEPTED) {

                        Driver driver = driverRepository.findById(driverId)
                                        .orElseThrow(() -> new ResourceNotFoundException(
                                                        "Driver not found: " + driverId));

                        boolean hasAnotherAcceptedReservation = reservationRepository.existsByDriverIdAndStatus(
                                        driverId,
                                        ReservationStatus.ACCEPTED);

                        if (driver.getStatus() == DriverStatus.ON_TRIP
                                        && !hasAnotherAcceptedReservation) {

                                driverService.updateStatus(
                                                driverId,
                                                DriverStatus.AVAILABLE);
                        }
                }

                log.info(
                                "Released driver reservation after trip cancellation: driverId={}, tripId={}, previousStatus={}",
                                driverId,
                                tripId,
                                previousStatus);
        }
}