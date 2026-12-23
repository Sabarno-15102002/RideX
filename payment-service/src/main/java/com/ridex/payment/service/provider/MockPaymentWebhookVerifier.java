package com.ridex.payment.service.provider;

import org.springframework.stereotype.Component;

import com.ridex.payment.service.PaymentWebhookVerifier;

@Component
public class MockPaymentWebhookVerifier implements PaymentWebhookVerifier {

    @Override
    public String provider() {
        return "mock";
    }

    @Override
    public boolean verify(byte[] rawPayload, String signature) {
        return rawPayload != null
                && "mock-valid-signature".equals(signature);
    }
}