package com.ridex.payment.service.health;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

import com.ridex.payment.repository.OutboxEventRepository;

import lombok.RequiredArgsConstructor;

@Component("outbox")
@RequiredArgsConstructor
public class OutboxHealthIndicator implements HealthIndicator {

    private final OutboxEventRepository repository;

    @Value("${ridex.health.outbox.warning-unpublished-events:100}")
    private long warningThreshold;

    @Value("${ridex.health.outbox.critical-unpublished-events:500}")
    private long criticalThreshold;

    @Value("${ridex.health.outbox.critical-oldest-age:300s}")
    private Duration criticalOldestAge;

    @Override
    public Health health() {

        try {
            long pendingCount = repository.countByPublishedAtIsNull();

            Optional<Instant> oldestCreatedAt = repository.findOldestUnpublishedCreatedAt();

            long oldestAgeSeconds = oldestCreatedAt
                    .map(createdAt -> Math.max(
                            0,
                            Duration.between(createdAt, Instant.now()).getSeconds()))
                    .orElse(0L);

            Health.Builder builder;

            if (pendingCount >= criticalThreshold
                    || oldestAgeSeconds >= criticalOldestAge.getSeconds()) {

                builder = Health.status(Status.DOWN);

            } else if (pendingCount >= warningThreshold) {

                builder = Health.status(Status.OUT_OF_SERVICE);

            } else {

                builder = Health.up();
            }

            return builder
                    .withDetail("pendingEvents", pendingCount)
                    .withDetail("oldestPendingAgeSeconds", oldestAgeSeconds)
                    .withDetail("warningThreshold", warningThreshold)
                    .withDetail("criticalThreshold", criticalThreshold)
                    .build();

        } catch (Exception exception) {

            return Health.down()
                    .withDetail("reason", "outbox-query-failed")
                    .build();
        }
    }
}