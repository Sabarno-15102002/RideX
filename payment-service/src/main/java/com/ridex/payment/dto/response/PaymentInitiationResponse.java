package com.ridex.payment.dto.response;

import java.util.UUID;

import com.ridex.payment.dto.PaymentAttemptStatus;

public record PaymentInitiationResponse(
        UUID paymentId,
        UUID attemptId,
        String provider,
        String providerOrderId,
        String keyId,
        long amountPaise,
        String currency,
        PaymentAttemptStatus status
) {
}