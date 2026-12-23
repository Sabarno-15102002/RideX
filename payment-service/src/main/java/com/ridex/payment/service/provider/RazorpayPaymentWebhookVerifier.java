package com.ridex.payment.service.provider;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.service.PaymentWebhookVerifier;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class RazorpayPaymentWebhookVerifier implements PaymentWebhookVerifier {

    private final PaymentProperties properties;

    @Override
    public String provider() {
        return "razorpay";
    }

    @Override
    public boolean verify(byte[] rawPayload, String signature) {

        String secret = properties.getRazorpay().getWebhookSecret();

        if (rawPayload == null
                || signature == null
                || secret == null
                || secret.isBlank()
                || !signature.matches("[0-9a-fA-F]{64}")) {

            return false;
        }

        try {
            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(new SecretKeySpec(
                    secret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"));

            byte[] expected = mac.doFinal(rawPayload);

            byte[] actual = HexFormat.of().parseHex(signature);

            return MessageDigest.isEqual(expected, actual);

        } catch (NoSuchAlgorithmException
                | InvalidKeyException
                | IllegalArgumentException ex) {

            return false;
        }
    }
}