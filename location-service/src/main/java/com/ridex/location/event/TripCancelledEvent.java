package com.ridex.location.event;

import java.time.Instant;
import java.util.UUID;

public record TripCancelledEvent(
        UUID eventId,
        UUID tripId,
        UUID riderId,
        UUID driverId,
        Instant cancelledAt
) {}