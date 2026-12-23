package com.ridex.payment.dto;

public record PaymentProviderWebhook(
        String providerPaymentId,
        String idempotencyKey,
        String status,
        String eventId,
        String failureReason,
        String providerOrderId,
        Long amountPaise,
        String currency
) {

    public PaymentProviderWebhook(
            String providerPaymentId,
            String idempotencyKey,
            String status,
            String eventId,
            String failureReason) {

        this(
                providerPaymentId,
                idempotencyKey,
                status,
                eventId,
                failureReason,
                null,
                null,
                null);
    }

    public PaymentProviderWebhook(
            String providerPaymentId,
            String idempotencyKey,
            String status,
            String eventId,
            String failureReason,
            String providerOrderId) {

        this(
                providerPaymentId,
                idempotencyKey,
                status,
                eventId,
                failureReason,
                providerOrderId,
                null,
                null);
    }
}