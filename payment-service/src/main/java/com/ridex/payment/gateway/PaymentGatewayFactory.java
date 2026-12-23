
package com.ridex.payment.gateway;

import org.springframework.stereotype.Component;

import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.exception.IllegalOperationException;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class PaymentGatewayFactory {

    private final PaymentProperties properties;
    private final MockPaymentGateway mockPaymentGateway;
    private final RazorpayPaymentGateway razorpayPaymentGateway;

    public PaymentGateway getGateway() {

        String provider = properties.getProvider();

        if (provider == null || provider.isBlank()) {
            throw new IllegalOperationException(
                    "Payment provider is not configured"
            );
        }

        return switch (provider.trim().toLowerCase()) {

            case "mock" -> mockPaymentGateway;

            case "razorpay" -> razorpayPaymentGateway;

            default -> throw new IllegalOperationException(
                    "Unsupported payment provider: " + provider
            );
        };
    }
}
