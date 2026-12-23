package com.ridex.payment.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.ridex.payment.dto.PaymentRefundStatus;
import com.ridex.payment.dto.PaymentStatus;

public record PaymentRefundResponse(
        UUID refundId,
        UUID paymentId,
        String providerRefundId,
        BigDecimal amount,
        String currency,
        PaymentRefundStatus status,
        PaymentStatus paymentStatus,
        Instant createdAt,
        Instant updatedAt
) {
}