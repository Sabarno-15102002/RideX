package com.ridex.trip.event.consumer;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.ridex.trip.event.event.DriverTripCancellationRequestedEvent;
import com.ridex.trip.service.TripService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class DriverTripCancellationRequestedConsumer {

    private final TripService tripService;

    @KafkaListener(
            topics = "driver.trip.cancellation.requested",
            groupId = "trip-service",
            containerFactory =
                    "driverTripCancellationRequestedKafkaListenerContainerFactory"
    )
    public void consume(DriverTripCancellationRequestedEvent event) {
        tripService.handleDriverTripCancellationRequested(event);
    }
}