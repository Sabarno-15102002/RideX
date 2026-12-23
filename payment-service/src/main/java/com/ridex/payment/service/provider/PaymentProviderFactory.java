
package com.ridex.payment.service.provider;

import org.springframework.stereotype.Component;

import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.exception.IllegalOperationException;
import com.ridex.payment.service.PaymentProvider;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class PaymentProviderFactory {

    private final PaymentProperties properties;

    private final MockPaymentProvider mockPaymentProvider;

    public PaymentProvider getProvider() {

        String provider = properties.getProvider();

        if (provider == null || provider.isBlank()) {
            throw new IllegalOperationException(
                    "Payment provider is not configured"
            );
        }

        return switch (provider.trim().toLowerCase()) {

            case "mock" -> mockPaymentProvider;

            default -> throw new IllegalOperationException(
                    "Unsupported payment provider: " + provider
            );
        };
    }
}
