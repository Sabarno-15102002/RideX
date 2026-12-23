package com.ridex.payment.gateway;

import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.entity.PaymentRefund;

public interface PaymentGateway {

    GatewayOrder createOrder(
            Payment payment,
            PaymentAttempt attempt);

    GatewayPayment verifyPayment(
            Payment payment,
            PaymentAttempt attempt,
            String providerPaymentId,
            String signature);

    GatewayRefund createRefund(
            Payment payment,
            PaymentRefund refund);
}