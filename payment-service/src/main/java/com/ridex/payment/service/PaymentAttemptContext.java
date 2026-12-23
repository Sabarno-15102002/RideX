package com.ridex.payment.service;

import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;

public record PaymentAttemptContext(
        Payment payment,
        PaymentAttempt attempt
) {
}