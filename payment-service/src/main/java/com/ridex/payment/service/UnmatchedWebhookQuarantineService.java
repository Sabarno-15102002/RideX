package com.ridex.payment.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.dto.UnmatchedWebhookStatus;
import com.ridex.payment.entity.UnmatchedProviderWebhook;
import com.ridex.payment.repository.UnmatchedProviderWebhookRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class UnmatchedWebhookQuarantineService {

    private final UnmatchedProviderWebhookRepository repository;
    private final PaymentMetrics paymentMetrics;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void quarantine(
            String provider,
            PaymentProviderRefundWebhook webhook,
            String rawPayload,
            String reason) {

        Instant now = Instant.now();

        int inserted = repository.insertIfAbsent(
                UUID.randomUUID(),
                provider,
                webhook.eventId(),
                "refund." + webhook.status().toLowerCase(),
                webhook.providerPaymentId(),
                webhook.providerRefundId(),
                webhook.status().toUpperCase(),
                webhook.amountPaise(),
                webhook.currency(),
                truncate(reason, 1000),
                rawPayload,
                now);

        if (inserted == 1) {
            paymentMetrics.recordQuarantineCreated();
        } else {
            paymentMetrics.recordQuarantineDuplicate();
        }
    }

    @Transactional
    public List<UUID> claimDue() {

        Instant now = Instant.now();

        List<UnmatchedProviderWebhook> due = repository.findDueForUpdate(now);

        for (UnmatchedProviderWebhook webhook : due) {

            webhook.setStatus(UnmatchedWebhookStatus.RETRYING);
            webhook.setRetryCount(webhook.getRetryCount() + 1);
            webhook.setLastAttemptAt(now);

            // Five-minute lease. If the process crashes,
            // the record becomes eligible again.
            webhook.setNextAttemptAt(now.plus(5, ChronoUnit.MINUTES));
            webhook.setUpdatedAt(now);
        }

        repository.saveAll(due);

        return due.stream()
                .map(UnmatchedProviderWebhook::getId)
                .toList();
    }

    @Transactional(readOnly = true)
    public UnmatchedProviderWebhook get(UUID id) {

        return repository.findById(id)
                .orElseThrow(() -> new IllegalStateException(
                        "Quarantined webhook not found: " + id));
    }

    @Transactional
    public void markResolved(UUID id) {

        UnmatchedProviderWebhook webhook = getForUpdate(id);

        webhook.setStatus(UnmatchedWebhookStatus.RESOLVED);
        webhook.setResolvedAt(Instant.now());
        webhook.setUpdatedAt(Instant.now());
        webhook.setNextAttemptAt(null);

        paymentMetrics.recordQuarantineResolved();
    }

    @Transactional
    public void markFailed(UUID id, String reason) {

        UnmatchedProviderWebhook webhook = getForUpdate(id);

        Instant now = Instant.now();

        webhook.setFailureReason(truncate(reason, 1000));
        webhook.setLastAttemptAt(now);
        webhook.setUpdatedAt(now);

        if (webhook.getRetryCount() >= webhook.getMaxRetries()) {

            webhook.setStatus(UnmatchedWebhookStatus.EXHAUSTED);
            webhook.setNextAttemptAt(null);

            paymentMetrics.recordQuarantineExhausted();

        } else {

            webhook.setStatus(UnmatchedWebhookStatus.PENDING);

            long delayMinutes = Math.min(
                    1L << Math.min(webhook.getRetryCount(), 8),
                    360L);

            webhook.setNextAttemptAt(
                    now.plus(delayMinutes, ChronoUnit.MINUTES));
        }
    }

    private UnmatchedProviderWebhook getForUpdate(UUID id) {

        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> new IllegalStateException(
                        "Quarantined webhook not found: " + id));
    }

    private String truncate(String value, int maxLength) {

        if (value == null) {
            return null;
        }

        return value.length() <= maxLength
                ? value
                : value.substring(0, maxLength);
    }
}