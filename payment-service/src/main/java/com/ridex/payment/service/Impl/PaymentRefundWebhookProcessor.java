package com.ridex.payment.service.Impl;

import java.time.Instant;
import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.exception.IllegalOperationException;
import com.ridex.payment.gateway.GatewayRefund;
import com.ridex.payment.repository.PaymentProviderEventRepository;
import com.ridex.payment.service.RefundFinalizationService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PaymentRefundWebhookProcessor {

        private final PaymentProviderEventRepository paymentProviderEventRepository;
        private final RefundFinalizationService refundFinalizationService;
        private final PaymentMetrics paymentMetrics;

        @Transactional
        public void process(PaymentProviderRefundWebhook webhook) {

                long startedAt = System.nanoTime();

                try {

                        processInternal(webhook);

                        paymentMetrics.recordWebhookProcessed("refund");

                } catch (RuntimeException ex) {

                        paymentMetrics.recordWebhookFailed("refund");
                        throw ex;

                } finally {

                        paymentMetrics.recordWebhookProcessingDuration(
                                        "refund",
                                        System.nanoTime() - startedAt);
                }
        }

        private void processInternal(PaymentProviderRefundWebhook webhook) {
                if (webhook == null) {
                        throw new IllegalOperationException(
                                        "Refund webhook is required");
                }

                if (webhook.eventId() == null || webhook.eventId().isBlank()) {
                        throw new IllegalOperationException(
                                        "Provider event ID is required");
                }

                if (webhook.status() == null || webhook.status().isBlank()) {
                        throw new IllegalOperationException(
                                        "Refund status is required");
                }

                if (webhook.providerRefundId() == null
                                || webhook.providerRefundId().isBlank()
                                || webhook.providerPaymentId() == null
                                || webhook.providerPaymentId().isBlank()) {

                        throw new IllegalOperationException(
                                        "Provider refund ID and payment ID are required");
                }

                if (webhook.amountPaise() == null
                                || webhook.amountPaise() <= 0
                                || webhook.currency() == null
                                || webhook.currency().isBlank()) {

                        throw new IllegalOperationException(
                                        "Valid refund amount and currency are required");
                }

                String normalizedStatus = webhook.status().toLowerCase(Locale.ROOT);

                String eventType = "refund." + normalizedStatus;

                int inserted = paymentProviderEventRepository.insertIfAbsent(
                                webhook.eventId(),
                                webhook.providerPaymentId(),
                                eventType,
                                Instant.now());

                if (inserted == 0) {

                        paymentMetrics.recordWebhookDuplicate("refund");
                        return;
                }

                GatewayRefund gatewayRefund = new GatewayRefund(
                                webhook.providerRefundId(),
                                webhook.providerPaymentId(),
                                webhook.amountPaise(),
                                webhook.currency(),
                                normalizedStatus,
                                webhook.failureReason());

                refundFinalizationService.finalizeRefundByProviderPaymentId(
                                gatewayRefund);

                int updated = paymentProviderEventRepository.markProcessed(
                                webhook.eventId(),
                                Instant.now());

                if (updated != 1) {
                        throw new IllegalStateException(
                                        "Unable to mark refund webhook as processed");
                }
        }
}