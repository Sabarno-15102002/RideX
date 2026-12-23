package com.ridex.payment.service;

import com.ridex.payment.dto.PaymentProviderRefundWebhook;

public interface PaymentRefundWebhookService {

    void process(PaymentProviderRefundWebhook webhook);

    void process(
            PaymentProviderRefundWebhook webhook,
            String provider,
            String rawPayload);
}