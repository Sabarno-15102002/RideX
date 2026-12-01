package com.ridex.auth.event;

import java.time.Instant;
import java.util.UUID;

public record DriverApplicationApprovedEvent(
        UUID eventId,
        UUID applicationId,
        UUID userId,
        String name,
        Instant approvedAt
) {
}
