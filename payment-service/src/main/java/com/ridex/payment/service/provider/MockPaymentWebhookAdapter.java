package com.ridex.payment.service.provider;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.payment.dto.PaymentProviderWebhook;
import com.ridex.payment.exception.PaymentProviderException;
import com.ridex.payment.service.PaymentWebhookAdapter;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class MockPaymentWebhookAdapter implements PaymentWebhookAdapter {

    private final ObjectMapper objectMapper;

    @Override
    public String provider() {
        return "mock";
    }

    @Override
    public Optional<PaymentProviderWebhook> adapt(
            String payload,
            String providerEventId) {

        try {
            PaymentProviderWebhook webhook = objectMapper.readValue(
                    payload,
                    PaymentProviderWebhook.class);

            if (webhook.eventId() == null
                    || webhook.eventId().isBlank()) {

                throw new PaymentProviderException(
                        "Mock webhook eventId is required");
            }

            return Optional.of(webhook);

        } catch (PaymentProviderException ex) {
            throw ex;

        } catch (Exception ex) {
            throw new PaymentProviderException(
                    "Invalid mock webhook payload");
        }
    }
}