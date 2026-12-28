
package com.ridex.trip.event.consumer;

import static org.mockito.Mockito.verify;
import java.time.Instant;
import java.util.UUID;

import com.ridex.trip.event.event.DriverTripCancellationRequestedEvent;
import com.ridex.trip.service.TripService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DriverTripCancellationRequestedConsumerTest {

        @Mock
        private TripService tripService;

        @InjectMocks
        private DriverTripCancellationRequestedConsumer consumer;

        private DriverTripCancellationRequestedEvent event;

        @BeforeEach
        void setUp() {
                event = new DriverTripCancellationRequestedEvent(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                "VEHICLE_ISSUE",
                                "Vehicle has a mechanical issue",
                                Instant.now());
        }

        @Test
        void consume_shouldDelegateEventToTripService() {
                consumer.consume(event);

                verify(tripService)
                                .handleDriverTripCancellationRequested(event);
        }

        @Test
        void consume_shouldPropagateServiceFailure() {
                org.mockito.Mockito.doThrow(
                                new RuntimeException("Processing failed"))
                                .when(tripService)
                                .handleDriverTripCancellationRequested(event);

                org.junit.jupiter.api.Assertions.assertThrows(
                                RuntimeException.class,
                                () -> consumer.consume(event));

                verify(tripService)
                                .handleDriverTripCancellationRequested(event);
        }
}
