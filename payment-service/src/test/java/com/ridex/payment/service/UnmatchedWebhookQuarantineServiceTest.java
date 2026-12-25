package com.ridex.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.dto.UnmatchedWebhookStatus;
import com.ridex.payment.entity.UnmatchedProviderWebhook;
import com.ridex.payment.repository.UnmatchedProviderWebhookRepository;

@ExtendWith(MockitoExtension.class)
class UnmatchedWebhookQuarantineServiceTest {

        @Mock
        private UnmatchedProviderWebhookRepository repository;

        @Mock
        private PaymentMetrics paymentMetrics;

        private UnmatchedWebhookQuarantineService service;

        @BeforeEach
        void setUp() {
                service = new UnmatchedWebhookQuarantineService(repository, paymentMetrics);
        }

        @Test
        void quarantinesWebhookUsingAtomicInsert() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_unknown",
                                "PROCESSED",
                                "evt-1",
                                12550L,
                                "INR",
                                null);

                when(repository.insertIfAbsent(
                                any(),
                                eq("razorpay"),
                                eq("evt-1"),
                                eq("refund.processed"),
                                eq("pay_unknown"),
                                eq("rfnd_123"),
                                eq("PROCESSED"),
                                eq(12550L),
                                eq("INR"),
                                eq("Refund not found"),
                                eq("{\"event\":\"refund.processed\"}"),
                                any(Instant.class)))
                                .thenReturn(1);

                service.quarantine(
                                "razorpay",
                                webhook,
                                "{\"event\":\"refund.processed\"}",
                                "Refund not found");

                verify(repository).insertIfAbsent(
                                any(),
                                eq("razorpay"),
                                eq("evt-1"),
                                eq("refund.processed"),
                                eq("pay_unknown"),
                                eq("rfnd_123"),
                                eq("PROCESSED"),
                                eq(12550L),
                                eq("INR"),
                                eq("Refund not found"),
                                eq("{\"event\":\"refund.processed\"}"),
                                any(Instant.class));

                verify(paymentMetrics).recordQuarantineCreated();
        }

        @Test
        void doesNotCreateDuplicateQuarantineRecord() {

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_unknown",
                                "PROCESSED",
                                "evt-1",
                                12550L,
                                "INR",
                                null);

                when(repository.insertIfAbsent(
                                any(),
                                eq("razorpay"),
                                eq("evt-1"),
                                eq("refund.processed"),
                                eq("pay_unknown"),
                                eq("rfnd_123"),
                                eq("PROCESSED"),
                                eq(12550L),
                                eq("INR"),
                                eq("Refund not found"),
                                eq("{\"event\":\"refund.processed\"}"),
                                any(Instant.class)))
                                .thenReturn(0);

                service.quarantine(
                                "razorpay",
                                webhook,
                                "{\"event\":\"refund.processed\"}",
                                "Refund not found");

                verify(repository).insertIfAbsent(
                                any(),
                                eq("razorpay"),
                                eq("evt-1"),
                                eq("refund.processed"),
                                eq("pay_unknown"),
                                eq("rfnd_123"),
                                eq("PROCESSED"),
                                eq(12550L),
                                eq("INR"),
                                eq("Refund not found"),
                                eq("{\"event\":\"refund.processed\"}"),
                                any(Instant.class));

                verify(paymentMetrics).recordQuarantineDuplicate();

                verify(paymentMetrics, never()).recordQuarantineCreated();
        }

        @Test
        void claimsDueRecordsAndIncrementsRetryCount() {

                UUID id = UUID.randomUUID();

                UnmatchedProviderWebhook webhook = new UnmatchedProviderWebhook();
                webhook.setId(id);
                webhook.setRetryCount(0);
                webhook.setStatus(UnmatchedWebhookStatus.PENDING);

                when(repository.findDueForUpdate(any(Instant.class)))
                                .thenReturn(List.of(webhook));

                List<UUID> claimed = service.claimDue();

                assertEquals(List.of(id), claimed);
                assertEquals(1, webhook.getRetryCount());
                assertEquals(UnmatchedWebhookStatus.RETRYING, webhook.getStatus());
                assertNotNull(webhook.getLastAttemptAt());
                assertNotNull(webhook.getNextAttemptAt());

                verify(repository).saveAll(List.of(webhook));
        }

        @Test
        void marksWebhookResolved() {

                UUID id = UUID.randomUUID();

                UnmatchedProviderWebhook webhook = new UnmatchedProviderWebhook();
                webhook.setId(id);
                webhook.setStatus(UnmatchedWebhookStatus.RETRYING);

                when(repository.findByIdForUpdate(id))
                                .thenReturn(Optional.of(webhook));

                service.markResolved(id);

                assertEquals(UnmatchedWebhookStatus.RESOLVED, webhook.getStatus());
                assertNotNull(webhook.getResolvedAt());
                assertNull(webhook.getNextAttemptAt());

                verify(paymentMetrics).recordQuarantineResolved();
        }

        @Test
        void marksWebhookPendingWhenRetriesRemain() {

                UUID id = UUID.randomUUID();

                UnmatchedProviderWebhook webhook = new UnmatchedProviderWebhook();
                webhook.setId(id);
                webhook.setStatus(UnmatchedWebhookStatus.RETRYING);
                webhook.setRetryCount(2);
                webhook.setMaxRetries(10);

                when(repository.findByIdForUpdate(id))
                                .thenReturn(Optional.of(webhook));

                service.markFailed(id, "Refund still not found");

                assertEquals(UnmatchedWebhookStatus.PENDING, webhook.getStatus());
                assertEquals("Refund still not found", webhook.getFailureReason());
                assertNotNull(webhook.getNextAttemptAt());
        }

        @Test
        void exhaustsWebhookWhenRetryLimitIsReached() {

                UUID id = UUID.randomUUID();

                UnmatchedProviderWebhook webhook = new UnmatchedProviderWebhook();
                webhook.setId(id);
                webhook.setStatus(UnmatchedWebhookStatus.RETRYING);
                webhook.setRetryCount(10);
                webhook.setMaxRetries(10);

                when(repository.findByIdForUpdate(id))
                                .thenReturn(Optional.of(webhook));

                service.markFailed(id, "Still unmatched");

                assertEquals(UnmatchedWebhookStatus.EXHAUSTED, webhook.getStatus());
                assertNull(webhook.getNextAttemptAt());

                verify(paymentMetrics).recordQuarantineExhausted();
        }
}