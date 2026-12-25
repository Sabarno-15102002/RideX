package com.ridex.payment.service.health;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

import com.ridex.payment.dto.UnmatchedWebhookStatus;
import com.ridex.payment.repository.UnmatchedProviderWebhookRepository;

import lombok.RequiredArgsConstructor;

@Component("webhookReconciliation")
@RequiredArgsConstructor
public class WebhookReconciliationHealthIndicator implements HealthIndicator {

    private final UnmatchedProviderWebhookRepository repository;

    @Value("${ridex.health.webhook-reconciliation.warning-unresolved-events:50}")
    private long warningThreshold;

    @Override
    public Health health() {

        try {
            long pending = repository.countByStatus(
                    UnmatchedWebhookStatus.PENDING);

            long retrying = repository.countByStatus(
                    UnmatchedWebhookStatus.RETRYING);

            long exhausted = repository.countByStatus(
                    UnmatchedWebhookStatus.EXHAUSTED);

            long unresolved = pending + retrying;

            Health.Builder builder;

            if (unresolved >= warningThreshold || exhausted > 0) {

                builder = Health.status(Status.OUT_OF_SERVICE);

            } else {

                builder = Health.up();
            }

            return builder
                    .withDetail("pending", pending)
                    .withDetail("retrying", retrying)
                    .withDetail("exhausted", exhausted)
                    .withDetail("unresolved", unresolved)
                    .withDetail("warningThreshold", warningThreshold)
                    .build();

        } catch (Exception exception) {

            return Health.down()
                    .withDetail("reason", "webhook-reconciliation-query-failed")
                    .build();
        }
    }
}