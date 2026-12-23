package com.ridex.payment.gateway;

public record GatewayRefund(
        String refundId,
        String paymentId,
        long amountPaise,
        String currency,
        String status,
        String failureReason
) {

    public GatewayRefund(
            String refundId,
            String paymentId,
            long amountPaise,
            String currency,
            String status) {

        this(refundId, paymentId, amountPaise, currency, status, null);
    }
}