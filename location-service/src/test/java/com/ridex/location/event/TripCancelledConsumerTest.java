package com.ridex.location.event;

import com.ridex.location.service.DriverLocationService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.*;

class TripCancelledConsumerTest {

    @Test
    void delegatesEventUnchanged() {
        DriverLocationService service = mock(DriverLocationService.class);
        TripCancelledConsumer consumer = new TripCancelledConsumer(service);

        TripCancelledEvent event = new TripCancelledEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now());

        consumer.consume(event);

        verify(service).handleTripCancelled(event);
    }
}