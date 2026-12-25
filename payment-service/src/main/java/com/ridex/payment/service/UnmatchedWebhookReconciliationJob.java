package com.ridex.payment.service;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.entity.UnmatchedProviderWebhook;
import com.ridex.payment.service.Impl.PaymentRefundWebhookProcessor;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class UnmatchedWebhookReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(UnmatchedWebhookReconciliationJob.class);

    private final UnmatchedWebhookQuarantineService quarantineService;
    private final PaymentRefundWebhookProcessor processor;
    private final PaymentMetrics paymentMetrics;

    @Scheduled(fixedDelayString = "${payment.webhooks.reconciliation.fixed-delay-ms:30000}")
    public void reconcile() {

        List<UUID> ids = quarantineService.claimDue();

        for (UUID id : ids) {
            reconcileOne(id);
        }
    }

    private void reconcileOne(UUID id) {

        long startedAt = System.nanoTime();

        UnmatchedProviderWebhook stored;

        paymentMetrics.recordReconciliationAttempt();

        try {

            stored = quarantineService.get(id);

            PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                    stored.getProviderRefundId(),
                    stored.getProviderPaymentId(),
                    stored.getRefundStatus(),
                    stored.getEventId(),
                    stored.getAmountPaise(),
                    stored.getCurrency(),
                    stored.getFailureReason());

            processor.process(webhook);

        } catch (Exception ex) {

            paymentMetrics.recordReconciliationFailed();

            log.warn(
                    "Refund webhook reconciliation failed. quarantineId={}, reason={}",
                    id,
                    ex.getMessage());

            quarantineService.markFailed(id, ex.getMessage());

            paymentMetrics.recordReconciliationDuration(
                    System.nanoTime() - startedAt);

            return;
        }

        quarantineService.markResolved(id);

        paymentMetrics.recordReconciliationSucceeded();

        paymentMetrics.recordReconciliationDuration(
                System.nanoTime() - startedAt);

        log.info(
                "Resolved quarantined refund webhook. eventId={}, quarantineId={}",
                stored.getEventId(),
                id);
    }
}