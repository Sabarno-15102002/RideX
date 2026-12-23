package com.ridex.payment.service;

import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentRefund;

public record RefundPreparationContext(
        Payment payment,
        PaymentRefund refund,
        boolean createdNow
) {
}