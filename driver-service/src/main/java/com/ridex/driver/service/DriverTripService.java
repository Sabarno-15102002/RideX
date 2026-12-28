package com.ridex.driver.service;

import java.util.UUID;

import com.ridex.driver.dto.request.CancelDriverTripRequest;
import com.ridex.driver.event.TripCancelledEvent;
import com.ridex.driver.event.TripCompletedEvent;

public interface DriverTripService {

    void acceptTrip(UUID userId, UUID tripId);

    void rejectTrip(UUID userId, UUID tripId);

    void cancelTrip(UUID userId, UUID tripId, CancelDriverTripRequest request);

    void arriveAtPickup(UUID userId, UUID tripId);

    void startTrip(UUID userId, UUID tripId);

    void completeTrip(UUID userId, UUID tripId);

    void handleTripCompleted(TripCompletedEvent event);

    void handleTripCancelled(TripCancelledEvent event);

}
