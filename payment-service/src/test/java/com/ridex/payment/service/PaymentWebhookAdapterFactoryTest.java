package com.ridex.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.ridex.payment.exception.PaymentProviderException;

class PaymentWebhookAdapterFactoryTest {

    @Test
    void resolvesProviderCaseInsensitively() {

        PaymentWebhookAdapter mockAdapter = mock(PaymentWebhookAdapter.class);

        when(mockAdapter.provider()).thenReturn("mock");

        PaymentWebhookAdapterFactory factory = new PaymentWebhookAdapterFactory(List.of(mockAdapter));

        assertSame(mockAdapter, factory.getAdapter("MOCK"));
    }

    @Test
    void rejectsUnknownProvider() {

        PaymentWebhookAdapter mockAdapter = mock(PaymentWebhookAdapter.class);

        when(mockAdapter.provider()).thenReturn("mock");

        PaymentWebhookAdapterFactory factory = new PaymentWebhookAdapterFactory(List.of(mockAdapter));

        assertThrows(
                PaymentProviderException.class,
                () -> factory.getAdapter("unknown"));
    }
}