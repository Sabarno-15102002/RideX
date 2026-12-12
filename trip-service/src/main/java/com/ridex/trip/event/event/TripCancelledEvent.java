package com.ridex.trip.event.event;

import java.time.Instant;
import java.util.UUID;

public record TripCancelledEvent(
        UUID eventId,
        UUID tripId,
        UUID riderId,
        UUID driverId,
        Instant cancelledAt
) {}