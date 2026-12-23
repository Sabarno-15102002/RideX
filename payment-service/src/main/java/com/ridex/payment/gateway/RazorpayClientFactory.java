package com.ridex.payment.gateway;

import org.springframework.stereotype.Component;

import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.exception.PaymentProviderException;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class RazorpayClientFactory {

    private final PaymentProperties properties;

    public RazorpayClient createClient() {

        String keyId = properties.getRazorpay().getKeyId();
        String keySecret = properties.getRazorpay().getKeySecret();

        if (keyId == null || keyId.isBlank()
                || keySecret == null || keySecret.isBlank()) {
            throw new PaymentProviderException(
                    "Razorpay API credentials are not configured"
            );
        }

        try {
            return new RazorpayClient(keyId, keySecret);
        } catch (RazorpayException ex) {
            throw new PaymentProviderException(
                    "Unable to initialize Razorpay client"
            );
        }
    }
}
