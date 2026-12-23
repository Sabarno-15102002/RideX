package com.ridex.payment.gateway;

public record GatewayPayment(
        String paymentId,
        String orderId,
        long amountPaise,
        String currency,
        String status
) {
}