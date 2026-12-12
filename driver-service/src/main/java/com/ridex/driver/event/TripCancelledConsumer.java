package com.ridex.driver.event;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.ridex.driver.service.DriverTripService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class TripCancelledConsumer {

    private final DriverTripService driverTripService;

    @KafkaListener(
            topics = "trip.cancelled",
            groupId = "driver-service",
            containerFactory = "tripCancelledKafkaListenerContainerFactory"
    )
    public void consume(TripCancelledEvent event) {
        driverTripService.handleTripCancelled(event);
    }
}