package com.ridex.payment.service.provider;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MockPaymentWebhookVerifierTest {

    private final MockPaymentWebhookVerifier verifier = new MockPaymentWebhookVerifier();

    @Test
    void identifiesMockProvider() {
        assertEquals("mock", verifier.provider());
    }

    @Test
    void acceptsMockValidSignature() {

        byte[] payload = "{\"status\":\"SUCCESS\"}".getBytes(
                java.nio.charset.StandardCharsets.UTF_8);

        assertTrue(verifier.verify(
                payload,
                "mock-valid-signature"));
    }

    @Test
    void rejectsInvalidSignature() {

        assertFalse(verifier.verify(
                "payload".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8),
                "invalid-signature"));
    }

    @Test
    void rejectsNullSignature() {

        assertFalse(verifier.verify(
                "payload".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8),
                null));
    }

    @Test
    void rejectsNullPayload() {
        assertFalse(verifier.verify((byte[]) null, "signature"));
    }

    @Test
    void rejectsNullStringPayload() {
        assertFalse(verifier.verify((String) null, "signature"));
    }
}