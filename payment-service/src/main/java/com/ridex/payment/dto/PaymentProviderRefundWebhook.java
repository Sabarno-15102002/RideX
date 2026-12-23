package com.ridex.payment.dto;

public record PaymentProviderRefundWebhook(
        String providerRefundId,
        String providerPaymentId,
        String status,
        String eventId,
        Long amountPaise,
        String currency,
        String failureReason
) {
}