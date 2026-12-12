package com.ridex.driver.event;

import com.ridex.driver.service.DriverTripService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TripCancelledConsumerTest {

    @Mock
    private DriverTripService driverTripService;

    @InjectMocks
    private TripCancelledConsumer consumer;

    @Test
    void consume_shouldDelegateEventToDriverTripService() {

        TripCancelledEvent event = new TripCancelledEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now());

        consumer.consume(event);

        verify(driverTripService).handleTripCancelled(event);
    }

    @Test
    void consume_shouldPropagateServiceException() {

        TripCancelledEvent event = new TripCancelledEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now());

        doThrow(new RuntimeException("Processing failed"))
                .when(driverTripService)
                .handleTripCancelled(event);

        assertThrows(
                RuntimeException.class,
                () -> consumer.consume(event));
    }
}