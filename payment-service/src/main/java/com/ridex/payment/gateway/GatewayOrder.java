package com.ridex.payment.gateway;

public record GatewayOrder(
        String orderId,
        long amountPaise,
        String currency,
        String status
) {
}
