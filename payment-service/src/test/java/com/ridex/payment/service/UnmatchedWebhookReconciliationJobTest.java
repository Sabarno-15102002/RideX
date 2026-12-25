package com.ridex.payment.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.UnmatchedWebhookStatus;
import com.ridex.payment.entity.UnmatchedProviderWebhook;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.service.Impl.PaymentRefundWebhookProcessor;

@ExtendWith(MockitoExtension.class)
class UnmatchedWebhookReconciliationJobTest {

        @Mock
        private UnmatchedWebhookQuarantineService quarantineService;

        @Mock
        private PaymentRefundWebhookProcessor processor;

        @Mock
        private PaymentMetrics paymentMetrics;

        private UnmatchedWebhookReconciliationJob job;

        private UUID id;
        private UnmatchedProviderWebhook stored;

        @BeforeEach
        void setUp() {

                job = new UnmatchedWebhookReconciliationJob(
                                quarantineService,
                                processor,
                                paymentMetrics);

                id = UUID.randomUUID();

                stored = new UnmatchedProviderWebhook();
                stored.setId(id);
                stored.setProvider("razorpay");
                stored.setEventId("evt-reconcile-1");
                stored.setEventType("refund.processed");
                stored.setProviderPaymentId("pay_123");
                stored.setProviderRefundId("rfnd_123");
                stored.setRefundStatus("PROCESSED");
                stored.setAmountPaise(12550L);
                stored.setCurrency("INR");
                stored.setFailureReason(null);
                stored.setRawPayload("{\"event\":\"refund.processed\"}");
                stored.setStatus(UnmatchedWebhookStatus.RETRYING);
                stored.setRetryCount(1);
                stored.setMaxRetries(10);
                stored.setFirstReceivedAt(Instant.now());
        }

        @Test
        void successfullyReconcilesQuarantinedWebhook() {

                when(quarantineService.claimDue())
                                .thenReturn(List.of(id));

                when(quarantineService.get(id))
                                .thenReturn(stored);

                job.reconcile();

                verify(processor).process(argThat(webhook -> webhook.eventId().equals("evt-reconcile-1")
                                && webhook.providerPaymentId().equals("pay_123")
                                && webhook.providerRefundId().equals("rfnd_123")
                                && webhook.status().equals("PROCESSED")));

                verify(quarantineService).markResolved(id);
                verify(quarantineService, never())
                                .markFailed(any(), anyString());

                verify(paymentMetrics).recordReconciliationAttempt();
                verify(paymentMetrics).recordReconciliationSucceeded();
        }

        @Test
        void schedulesRetryWhenRefundIsStillUnknown() {

                when(quarantineService.claimDue())
                                .thenReturn(List.of(id));

                when(quarantineService.get(id))
                                .thenReturn(stored);

                doThrow(new ResourceNotFoundException("Refund not found"))
                                .when(processor)
                                .process(any());

                job.reconcile();

                verify(quarantineService).markFailed(
                                id,
                                "Refund not found");

                verify(quarantineService, never()).markResolved(id);

                verify(paymentMetrics).recordReconciliationAttempt();
                verify(paymentMetrics).recordReconciliationFailed();
        }

        @Test
        void doesNothingWhenNoWebhookIsDue() {

                when(quarantineService.claimDue())
                                .thenReturn(List.of());

                job.reconcile();

                verify(quarantineService).claimDue();
                verifyNoInteractions(processor);
        }
}