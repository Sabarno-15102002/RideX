package com.ridex.location.event;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.ridex.location.service.DriverLocationService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class TripCancelledConsumer {

    private final DriverLocationService driverLocationService;

    @KafkaListener(
            topics = "trip.cancelled",
            groupId = "location-service",
            containerFactory = "tripCancelledKafkaListenerContainerFactory"
    )
    public void consume(TripCancelledEvent event) {

        driverLocationService.handleTripCancelled(event);
    }
}