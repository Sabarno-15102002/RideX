package com.ridex.driver.event;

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
