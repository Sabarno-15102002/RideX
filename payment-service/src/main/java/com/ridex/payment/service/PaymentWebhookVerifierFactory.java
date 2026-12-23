package com.ridex.payment.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.ridex.payment.exception.PaymentProviderException;

@Component
public class PaymentWebhookVerifierFactory {

    private final Map<String, PaymentWebhookVerifier> verifiers;

    public PaymentWebhookVerifierFactory(
            List<PaymentWebhookVerifier> verifiers) {

        this.verifiers = verifiers.stream()
                .collect(Collectors.toUnmodifiableMap(
                        verifier -> verifier.provider()
                                .toLowerCase(Locale.ROOT),
                        Function.identity()));
    }

    public PaymentWebhookVerifier getVerifier(String provider) {

        PaymentWebhookVerifier verifier = verifiers.get(
                provider.toLowerCase(Locale.ROOT));

        if (verifier == null) {
            throw new PaymentProviderException(
                    "Unsupported webhook provider: " + provider);
        }

        return verifier;
    }
}