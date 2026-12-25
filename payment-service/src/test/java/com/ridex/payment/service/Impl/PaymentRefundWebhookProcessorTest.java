
package com.ridex.payment.service.Impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.exception.IllegalOperationException;
import com.ridex.payment.gateway.GatewayRefund;
import com.ridex.payment.repository.PaymentProviderEventRepository;
import com.ridex.payment.service.RefundFinalizationService;

@ExtendWith(MockitoExtension.class)
class PaymentRefundWebhookProcessorTest {

        @Mock
        private PaymentProviderEventRepository paymentProviderEventRepository;

        @Mock
        private RefundFinalizationService refundFinalizationService;

        @Mock
        private PaymentMetrics paymentMetrics;

        private PaymentRefundWebhookProcessor processor;

        @BeforeEach
        void setUp() {
                processor = new PaymentRefundWebhookProcessor(
                                paymentProviderEventRepository,
                                refundFinalizationService,
                                paymentMetrics);
        }

        @Test
        void processesRefundWebhookAndStoresProviderEvent() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-1",
                                12550L,
                                "INR",
                                null);

                when(paymentProviderEventRepository.insertIfAbsent(
                                eq("evt-refund-1"),
                                eq("pay_123"),
                                eq("refund.processed"),
                                any(Instant.class)))
                                .thenReturn(1);

                when(paymentProviderEventRepository.markProcessed(
                                eq("evt-refund-1"),
                                any(Instant.class)))
                                .thenReturn(1);

                processor.process(webhook);

                verify(refundFinalizationService)
                                .finalizeRefundByProviderPaymentId(
                                                argThat(refund -> refund.refundId().equals("rfnd_123")
                                                                && refund.paymentId().equals("pay_123")
                                                                && refund.amountPaise() == 12550L
                                                                && refund.currency().equals("INR")
                                                                && refund.status().equals("processed")));

                verify(paymentProviderEventRepository).insertIfAbsent(
                                eq("evt-refund-1"),
                                eq("pay_123"),
                                eq("refund.processed"),
                                any(Instant.class));

                verify(paymentProviderEventRepository).markProcessed(
                                eq("evt-refund-1"),
                                any(Instant.class));

                verify(paymentMetrics).recordWebhookProcessed("refund");
        }

        @Test
        void ignoresDuplicateRefundWebhookEvent() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-1",
                                12550L,
                                "INR",
                                null);

                when(paymentProviderEventRepository.insertIfAbsent(
                                eq("evt-refund-1"),
                                eq("pay_123"),
                                eq("refund.processed"),
                                any(Instant.class)))
                                .thenReturn(0);

                processor.process(webhook);

                verify(paymentProviderEventRepository).insertIfAbsent(
                                eq("evt-refund-1"),
                                eq("pay_123"),
                                eq("refund.processed"),
                                any(Instant.class));

                verifyNoInteractions(refundFinalizationService);

                verify(paymentMetrics).recordWebhookDuplicate("refund");

                verify(paymentProviderEventRepository, never())
                                .markProcessed(anyString(), any(Instant.class));
        }

        @Test
        void rejectsNullWebhook() {

                assertThrows(
                                IllegalOperationException.class,
                                () -> processor.process(null));

                verifyNoInteractions(
                                paymentProviderEventRepository,
                                refundFinalizationService);
        }

        @Test
        void rejectsWebhookWithMissingEventId() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                null,
                                12550L,
                                "INR",
                                null);

                assertThrows(
                                IllegalOperationException.class,
                                () -> processor.process(webhook));

                verifyNoInteractions(
                                paymentProviderEventRepository,
                                refundFinalizationService);
        }

        @Test
        void rejectsWebhookWithMissingStatus() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                null,
                                "evt-refund-2",
                                12550L,
                                "INR",
                                null);

                assertThrows(
                                IllegalOperationException.class,
                                () -> processor.process(webhook));

                verifyNoInteractions(
                                paymentProviderEventRepository,
                                refundFinalizationService);
        }

        @Test
        void rejectsWebhookWithMissingRefundId() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                null,
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-3",
                                12550L,
                                "INR",
                                null);

                assertThrows(
                                IllegalOperationException.class,
                                () -> processor.process(webhook));

                verifyNoInteractions(
                                paymentProviderEventRepository,
                                refundFinalizationService);
        }

        @Test
        void rejectsWebhookWithMissingPaymentId() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                null,
                                "PROCESSED",
                                "evt-refund-4",
                                12550L,
                                "INR",
                                null);

                assertThrows(
                                IllegalOperationException.class,
                                () -> processor.process(webhook));

                verifyNoInteractions(
                                paymentProviderEventRepository,
                                refundFinalizationService);
        }

        @Test
        void rejectsWebhookWithMissingAmount() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-5",
                                null,
                                "INR",
                                null);

                assertThrows(
                                IllegalOperationException.class,
                                () -> processor.process(webhook));

                verifyNoInteractions(
                                paymentProviderEventRepository,
                                refundFinalizationService);
        }

        @Test
        void rejectsWebhookWithZeroAmount() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-6",
                                0L,
                                "INR",
                                null);

                assertThrows(
                                IllegalOperationException.class,
                                () -> processor.process(webhook));

                verifyNoInteractions(
                                paymentProviderEventRepository,
                                refundFinalizationService);
        }

        @Test
        void rejectsWebhookWithMissingCurrency() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-7",
                                12550L,
                                null,
                                null);

                assertThrows(
                                IllegalOperationException.class,
                                () -> processor.process(webhook));

                verifyNoInteractions(
                                paymentProviderEventRepository,
                                refundFinalizationService);
        }

        @Test
        void doesNotFinalizeRefundWhenEventClaimFails() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-8",
                                12550L,
                                "INR",
                                null);

                when(paymentProviderEventRepository.insertIfAbsent(
                                eq("evt-refund-8"),
                                eq("pay_123"),
                                eq("refund.processed"),
                                any(Instant.class)))
                                .thenReturn(0);

                processor.process(webhook);

                verifyNoInteractions(refundFinalizationService);

                verify(paymentProviderEventRepository, never())
                                .markProcessed(anyString(), any(Instant.class));
        }

        @Test
        void propagatesRefundFinalizationFailure() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-9",
                                12550L,
                                "INR",
                                null);

                when(paymentProviderEventRepository.insertIfAbsent(
                                eq("evt-refund-9"),
                                eq("pay_123"),
                                eq("refund.processed"),
                                any(Instant.class)))
                                .thenReturn(1);

                doThrow(new IllegalStateException("Refund finalization failed"))
                                .when(refundFinalizationService)
                                .finalizeRefundByProviderPaymentId(any(GatewayRefund.class));

                assertThrows(
                                IllegalStateException.class,
                                () -> processor.process(webhook));

                verify(paymentProviderEventRepository, never())
                                .markProcessed(anyString(), any(Instant.class));
        }

        @Test
        void rejectsWhenProviderEventCannotBeMarkedProcessed() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-10",
                                12550L,
                                "INR",
                                null);

                when(paymentProviderEventRepository.insertIfAbsent(
                                eq("evt-refund-10"),
                                eq("pay_123"),
                                eq("refund.processed"),
                                any(Instant.class)))
                                .thenReturn(1);

                when(paymentProviderEventRepository.markProcessed(
                                eq("evt-refund-10"),
                                any(Instant.class)))
                                .thenReturn(0);

                assertThrows(
                                IllegalStateException.class,
                                () -> processor.process(webhook));

                verify(paymentMetrics).recordWebhookFailed("refund");

                verify(refundFinalizationService)
                                .finalizeRefundByProviderPaymentId(any(GatewayRefund.class));
        }
}
