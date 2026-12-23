package com.ridex.payment.service.provider;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ridex.payment.config.PaymentProperties;

class RazorpayPaymentWebhookVerifierTest {

    private static final String SECRET = "razorpay-webhook-test-secret";

    private PaymentProperties properties;
    private RazorpayPaymentWebhookVerifier verifier;

    @BeforeEach
    void setUp() {

        properties = new PaymentProperties();

        properties.getRazorpay().setWebhookSecret(SECRET);

        verifier = new RazorpayPaymentWebhookVerifier(properties);
    }

    @Test
    void identifiesRazorpayProvider() {
        assertEquals("razorpay", verifier.provider());
    }

    @Test
    void acceptsValidRawBodySignature() throws Exception {

        String rawBody = "{ \"event\": \"payment.captured\" }";

        assertTrue(verifier.verify(
                rawBody.getBytes(StandardCharsets.UTF_8),
                sign(rawBody)));
    }

    @Test
    void rejectsSignatureForDifferentBody() throws Exception {

        String original = "{\"event\":\"payment.captured\"}";

        String changed = "{ \"event\": \"payment.captured\" }";

        assertFalse(verifier.verify(
                changed.getBytes(StandardCharsets.UTF_8),
                sign(original)));
    }

    @Test
    void rejectsMalformedSignature() {

        assertFalse(verifier.verify(
                "payload".getBytes(StandardCharsets.UTF_8),
                "not-a-signature"));
    }

    @Test
    void rejectsMissingSignature() {

        assertFalse(verifier.verify(
                "payload".getBytes(StandardCharsets.UTF_8),
                null));
    }

    @Test
    void rejectsMissingSecret() {

        properties.getRazorpay().setWebhookSecret("");

        assertFalse(verifier.verify(
                "payload".getBytes(StandardCharsets.UTF_8),
                "0".repeat(64)));
    }

    @Test
    void rejectsNullPayload() {

        assertFalse(verifier.verify(
                (byte[]) null,
                "0".repeat(64)));
    }

    private String sign(String payload) throws Exception {

        Mac mac = Mac.getInstance("HmacSHA256");

        mac.init(new SecretKeySpec(
                SECRET.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"));

        byte[] result = mac.doFinal(
                payload.getBytes(StandardCharsets.UTF_8));

        return HexFormat.of().formatHex(result);
    }
}