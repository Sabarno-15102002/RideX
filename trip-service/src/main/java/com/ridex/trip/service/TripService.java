package com.ridex.trip.service;

import java.util.UUID;

import com.ridex.trip.dto.request.CancelTripRequest;
import com.ridex.trip.dto.request.CreateTripRequest;
import com.ridex.trip.dto.response.TripResponse;
import com.ridex.trip.dto.response.TripStatusResponse;
import com.ridex.trip.event.event.DriverArrivedEvent;
import com.ridex.trip.event.event.DriverMatchRequestedEvent;
import com.ridex.trip.event.event.DriverRideAcceptedEvent;
import com.ridex.trip.event.event.DriverRideExpiredEvent;
import com.ridex.trip.event.event.DriverRideRejectedEvent;
import com.ridex.trip.event.event.DriverTripCancellationRequestedEvent;
import com.ridex.trip.event.event.DriverTripCompletedEvent;
import com.ridex.trip.event.event.DriverTripStartedEvent;

public interface TripService {

    TripResponse createTrip(UUID userId, CreateTripRequest request);

    void assignDriver(DriverMatchRequestedEvent event);

    void handleDriverRideAccepted(DriverRideAcceptedEvent event);

    void handleDriverRideRejected(DriverRideRejectedEvent event);

    void handleDriverRideExpired(DriverRideExpiredEvent event);

    void handleDriverArrived(DriverArrivedEvent event);

    void handleDriverTripStarted(DriverTripStartedEvent event);

    void handleDriverTripCompleted(DriverTripCompletedEvent event);

    TripStatusResponse getTripStatus(UUID userId, UUID tripId);

    TripResponse getTrip(UUID userId, UUID tripId);

    void cancelTrip(
        UUID userId,
        UUID tripId,
        CancelTripRequest request);

    void handleDriverTripCancellationRequested(DriverTripCancellationRequestedEvent event);

}
