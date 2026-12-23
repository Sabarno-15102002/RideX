package com.ridex.payment.service;

import java.util.Optional;

import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.dto.PaymentProviderWebhook;

public interface PaymentWebhookAdapter {

    String provider();

    Optional<PaymentProviderWebhook> adapt(
            String payload,
            String providerEventId);

    default Optional<PaymentProviderRefundWebhook> adaptRefund(
            String payload,
            String providerEventId) {
        return Optional.empty();
    }
}