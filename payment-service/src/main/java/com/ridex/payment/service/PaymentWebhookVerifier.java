package com.ridex.payment.service;

import java.nio.charset.StandardCharsets;

public interface PaymentWebhookVerifier {

    String provider();

    boolean verify(byte[] rawPayload, String signature);

    default boolean verify(String payload, String signature) {
        return payload != null
                && verify(payload.getBytes(StandardCharsets.UTF_8), signature);
    }
}