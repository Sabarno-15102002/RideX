package com.ridex.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.ridex.payment.exception.PaymentProviderException;

class PaymentWebhookVerifierFactoryTest {

    @Test
    void resolvesProviderCaseInsensitively() {

        PaymentWebhookVerifier mockVerifier = mock(PaymentWebhookVerifier.class);

        when(mockVerifier.provider()).thenReturn("mock");

        PaymentWebhookVerifierFactory factory = new PaymentWebhookVerifierFactory(List.of(mockVerifier));

        assertSame(mockVerifier, factory.getVerifier("MOCK"));
    }

    @Test
    void rejectsUnknownProvider() {

        PaymentWebhookVerifier mockVerifier = mock(PaymentWebhookVerifier.class);

        when(mockVerifier.provider()).thenReturn("mock");

        PaymentWebhookVerifierFactory factory = new PaymentWebhookVerifierFactory(List.of(mockVerifier));

        assertThrows(
                PaymentProviderException.class,
                () -> factory.getVerifier("unknown"));
    }
}