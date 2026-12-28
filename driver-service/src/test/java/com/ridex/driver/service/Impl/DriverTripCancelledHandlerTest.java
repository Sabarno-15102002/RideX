package com.ridex.driver.service.Impl;

import com.ridex.driver.event.TripCancelledEvent;
import com.ridex.driver.repository.DriverRepository;
import com.ridex.driver.repository.ProcessedEventRepository;
import com.ridex.driver.service.DriverReservationService;
import com.ridex.driver.service.DriverService;
import com.ridex.driver.service.utilities.OutboxEventService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DriverTripCancelledHandlerTest {

        @Mock
        private OutboxEventService outboxEventService;

        @Mock
        private DriverRepository driverRepository;

        @Mock
        private DriverReservationService reservationService;

        @Mock
        private ProcessedEventRepository processedEventRepository;

        @Mock
        private DriverService driverService;

        @InjectMocks
        private DriverTripServiceImpl tripService;

        private UUID eventId;
        private UUID tripId;
        private UUID driverId;
        private UUID riderId;

        private TripCancelledEvent event;

        @BeforeEach
        void setUp() {
                eventId = UUID.randomUUID();
                tripId = UUID.randomUUID();
                driverId = UUID.randomUUID();
                riderId = UUID.randomUUID();

                event = new TripCancelledEvent(
                                eventId,
                                tripId,
                                riderId,
                                driverId,
                                Instant.now());
        }

        @Test
        void handleTripCancelled_releasesReservationAndMarksEventProcessed() {

                when(processedEventRepository.claimEvent(eventId))
                                .thenReturn(1);

                tripService.handleTripCancelled(event);

                verify(reservationService)
                                .releaseReservationForTripCancellation(driverId, tripId);

                verify(processedEventRepository).claimEvent(eventId);
        }

        @Test
        void handleTripCancelled_ignoresDuplicateEvent() {

                when(processedEventRepository.claimEvent(eventId))
                                .thenReturn(0);

                tripService.handleTripCancelled(event);

                verifyNoInteractions(reservationService);
                verify(processedEventRepository, never()).save(any());
        }

        @Test
        void handleTripCancelled_marksEventProcessedWhenNoDriverWasAssigned() {

                TripCancelledEvent eventWithoutDriver = new TripCancelledEvent(
                                eventId,
                                tripId,
                                riderId,
                                null,
                                Instant.now());

                when(processedEventRepository.claimEvent(eventId))
                                .thenReturn(1);

                tripService.handleTripCancelled(eventWithoutDriver);

                verifyNoInteractions(reservationService);
        }

        @Test
        void handleTripCancelled_doesNotMarkEventProcessedWhenReleaseFails() {

                when(processedEventRepository.claimEvent(eventId))
                                .thenReturn(1);

                doThrow(new RuntimeException("Reservation release failed"))
                                .when(reservationService)
                                .releaseReservationForTripCancellation(driverId, tripId);

                assertThrows(
                                RuntimeException.class,
                                () -> tripService.handleTripCancelled(event));

                verify(processedEventRepository).claimEvent(eventId);

                verify(reservationService)
                                .releaseReservationForTripCancellation(driverId, tripId);

                verify(processedEventRepository, never()).save(any());
        }

        @Test
        void handleTripCancelled_rejectsNullEvent() {

                assertThrows(
                                IllegalArgumentException.class,
                                () -> tripService.handleTripCancelled(null));

                verifyNoInteractions(reservationService, processedEventRepository);
        }

        @Test
        void handleTripCancelled_rejectsMissingEventId() {

                TripCancelledEvent invalidEvent = new TripCancelledEvent(
                                null,
                                tripId,
                                riderId,
                                driverId,
                                Instant.now());

                assertThrows(
                                IllegalArgumentException.class,
                                () -> tripService.handleTripCancelled(invalidEvent));

                verifyNoInteractions(reservationService, processedEventRepository);
        }

        @Test
        void handleTripCancelled_rejectsMissingTripId() {

                TripCancelledEvent invalidEvent = new TripCancelledEvent(
                                eventId,
                                null,
                                riderId,
                                driverId,
                                Instant.now());

                assertThrows(
                                IllegalArgumentException.class,
                                () -> tripService.handleTripCancelled(invalidEvent));

                verifyNoInteractions(reservationService, processedEventRepository);
        }

        @Test
        void handleTripCancelled_shouldNotReleaseReservationWhenEventHasNoDriver() {

                TripCancelledEvent eventWithoutDriver = new TripCancelledEvent(
                                eventId,
                                tripId,
                                riderId,
                                null,
                                Instant.now());

                when(processedEventRepository.claimEvent(eventId))
                                .thenReturn(1);

                tripService.handleTripCancelled(eventWithoutDriver);

                verify(reservationService, never())
                                .releaseReservationForTripCancellation(any(), any());

                verify(processedEventRepository).claimEvent(eventId);
        }

        @Test
        void handleTripCancelled_shouldPropagateReservationOwnershipMismatch() {

                when(processedEventRepository.claimEvent(eventId))
                                .thenReturn(1);

                doThrow(new IllegalStateException("Wrong driver"))
                                .when(reservationService)
                                .releaseReservationForTripCancellation(driverId, tripId);

                assertThrows(
                                IllegalStateException.class,
                                () -> tripService.handleTripCancelled(event));

                verify(reservationService)
                                .releaseReservationForTripCancellation(driverId, tripId);
        }
}