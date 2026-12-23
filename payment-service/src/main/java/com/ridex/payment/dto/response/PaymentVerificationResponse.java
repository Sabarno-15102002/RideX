package com.ridex.payment.dto.response;

import java.util.UUID;

import com.ridex.payment.dto.PaymentAttemptStatus;

public record PaymentVerificationResponse(
        UUID paymentId,
        UUID attemptId,
        String providerPaymentId,
        String providerStatus,
        PaymentAttemptStatus status
) {
}