package com.ridex.driver.event;

import java.time.Instant;
import java.util.UUID;

import com.ridex.driver.dto.CancellationReason;

public record DriverTripCancellationRequestedEvent(
        UUID eventId,
        UUID tripId,
        UUID driverId,
        CancellationReason reason,
        String description,
        Instant requestedAt
) {}