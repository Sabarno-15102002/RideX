
package com.ridex.payment.service.Impl;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.service.UnmatchedWebhookQuarantineService;

@ExtendWith(MockitoExtension.class)
class PaymentRefundWebhookServiceImplTest {

    @Mock
    private PaymentRefundWebhookProcessor processor;

    @Mock
    private UnmatchedWebhookQuarantineService quarantineService;

    private PaymentRefundWebhookServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PaymentRefundWebhookServiceImpl(
                processor,
                quarantineService);
    }

    @Test
    void delegatesNormalProcessingToProcessor() {

        PaymentProviderRefundWebhook webhook =
                new PaymentProviderRefundWebhook(
                        "rfnd_123",
                        "pay_123",
                        "PROCESSED",
                        "evt-refund-1",
                        12550L,
                        "INR",
                        null);

        service.process(webhook);

        verify(processor).process(webhook);

        verifyNoInteractions(quarantineService);
    }

    @Test
    void quarantinesRefundWhenProviderPaymentIsUnknown() {

        PaymentProviderRefundWebhook webhook =
                new PaymentProviderRefundWebhook(
                        "rfnd_123",
                        "pay_unknown",
                        "PROCESSED",
                        "evt-refund-2",
                        12550L,
                        "INR",
                        null);

        String provider = "razorpay";

        String payload = """
                {
                  "event":"refund.processed",
                  "payload":{
                    "refund":{
                      "entity":{
                        "id":"rfnd_123",
                        "payment_id":"pay_unknown",
                        "amount":12550,
                        "currency":"INR",
                        "status":"processed"
                      }
                    }
                  }
                }
                """;

        doThrow(new ResourceNotFoundException("Refund not found"))
                .when(processor)
                .process(webhook);

        service.process(webhook, provider, payload);

        verify(processor).process(webhook);

        verify(quarantineService).quarantine(
                provider,
                webhook,
                payload,
                "Refund not found");
    }

    @Test
    void doesNotQuarantineWhenProcessingSucceeds() {

        PaymentProviderRefundWebhook webhook =
                new PaymentProviderRefundWebhook(
                        "rfnd_123",
                        "pay_123",
                        "PROCESSED",
                        "evt-refund-3",
                        12550L,
                        "INR",
                        null);

        service.process(
                webhook,
                "razorpay",
                "{\"event\":\"refund.processed\"}");

        verify(processor).process(webhook);

        verifyNoInteractions(quarantineService);
    }

    @Test
    void propagatesUnexpectedProcessingFailures() {

        PaymentProviderRefundWebhook webhook =
                new PaymentProviderRefundWebhook(
                        "rfnd_123",
                        "pay_123",
                        "PROCESSED",
                        "evt-refund-4",
                        12550L,
                        "INR",
                        null);

        String payload = """
                {"event":"refund.processed"}
                """;

        doThrow(new IllegalStateException("Database unavailable"))
                .when(processor)
                .process(webhook);

        assertThrows(
                IllegalStateException.class,
                () -> service.process(
                        webhook,
                        "razorpay",
                        payload));

        verify(processor).process(webhook);

        verifyNoInteractions(quarantineService);
    }

    @Test
    void propagatesInvalidProviderResponseWithoutQuarantining() {

        PaymentProviderRefundWebhook webhook =
                new PaymentProviderRefundWebhook(
                        "rfnd_123",
                        "pay_123",
                        "PROCESSED",
                        "evt-refund-5",
                        10000L,
                        "INR",
                        null);

        doThrow(new IllegalArgumentException(
                "Refund amount mismatch"))
                .when(processor)
                .process(webhook);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.process(
                        webhook,
                        "razorpay",
                        "{\"event\":\"refund.processed\"}"));

        verifyNoInteractions(quarantineService);
    }
}
