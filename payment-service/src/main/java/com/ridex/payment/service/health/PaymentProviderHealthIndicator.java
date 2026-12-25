package com.ridex.payment.service.health;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

import com.ridex.payment.config.PaymentProperties;

import lombok.RequiredArgsConstructor;

@Component("paymentProvider")
@RequiredArgsConstructor
public class PaymentProviderHealthIndicator implements HealthIndicator {

    private final PaymentProperties properties;

    @Override
    public Health health() {

        String provider = properties.getProvider();

        if (provider == null || provider.isBlank()) {
            return unavailable("provider-not-configured");
        }

        String normalizedProvider = provider.trim().toLowerCase();

        switch (normalizedProvider) {

            case "mock":

                return Health.up()
                        .withDetail("provider", "mock")
                        .withDetail("configuration", "valid")
                        .build();

            case "razorpay":

                PaymentProperties.Razorpay razorpay = properties.getRazorpay();

                if (razorpay == null
                        || isBlank(razorpay.getKeyId())
                        || isBlank(razorpay.getKeySecret())
                        || isBlank(razorpay.getWebhookSecret())
                        || isBlank(razorpay.getCurrency())) {

                    return unavailable("razorpay-configuration-incomplete");
                }

                return Health.up()
                        .withDetail("provider", "razorpay")
                        .withDetail("configuration", "valid")
                        .build();

            default:

                return unavailable("unsupported-provider");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private Health unavailable(String reason) {

        return Health.status(Status.OUT_OF_SERVICE)
                .withDetail("reason", reason)
                .build();
    }
}