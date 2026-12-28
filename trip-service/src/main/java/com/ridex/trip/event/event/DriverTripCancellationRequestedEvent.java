package com.ridex.trip.event.event;

import java.time.Instant;
import java.util.UUID;

public record DriverTripCancellationRequestedEvent(
        UUID eventId,
        UUID tripId,
        UUID driverId,
        String reason,
        String description,
        Instant requestedAt
) {}