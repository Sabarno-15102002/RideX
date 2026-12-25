package com.ridex.payment.service.Impl;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentProviderWebhook;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.entity.PaymentProviderEvent;
import com.ridex.payment.exception.IllegalOperationException;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.repository.PaymentAttemptRepository;
import com.ridex.payment.repository.PaymentProviderEventRepository;
import com.ridex.payment.repository.PaymentRepository;
import com.ridex.payment.service.util.OutboxEventService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentWebhookServiceImplTest {

        @Mock
        PaymentProviderEventRepository providerEventRepository;

        @Mock
        PaymentRepository paymentRepository;

        @Mock
        PaymentAttemptRepository attemptRepository;

        @Mock
        OutboxEventService outboxEventService;

        @Mock
        PaymentMetrics paymentMetrics;

        @InjectMocks
        PaymentWebhookServiceImpl service;

        UUID paymentId;
        UUID tripId;
        UUID riderId;

        Payment payment;
        PaymentAttempt attempt;

        @BeforeEach
        void setUp() {

                paymentId = UUID.randomUUID();
                tripId = UUID.randomUUID();
                riderId = UUID.randomUUID();

                payment = new Payment();
                payment.setId(paymentId);
                payment.setTripId(tripId);
                payment.setRiderId(riderId);
                payment.setAmount(new BigDecimal("100.00"));
                payment.setCurrency("INR");
                payment.setStatus(PaymentStatus.PENDING);
                payment.setCreatedAt(Instant.now().minusSeconds(30));
                payment.setUpdatedAt(Instant.now());

                attempt = new PaymentAttempt();
                attempt.setId(UUID.randomUUID());
                attempt.setPaymentId(paymentId);
                attempt.setAttemptNumber(1);
                attempt.setIdempotencyKey(
                                "payment:" + paymentId + ":attempt:1");
                attempt.setProviderPaymentId("provider-123");
                attempt.setProviderOrderId("order-123");
                attempt.setAmount(new BigDecimal("100.00"));
                attempt.setCurrency("INR");
                attempt.setStatus(PaymentAttemptStatus.PROCESSING);
                attempt.setCreatedAt(Instant.now());
                attempt.setUpdatedAt(Instant.now());
        }

        private PaymentProviderWebhook webhook(
                        String eventId,
                        String status) {

                return new PaymentProviderWebhook(
                                "provider-123",
                                "idem-123",
                                status,
                                eventId,
                                "declined");
        }

        private void arrange() {

                when(providerEventRepository.existsById(any()))
                                .thenReturn(false);

                when(attemptRepository.findByProviderPaymentIdForUpdate(
                                "provider-123"))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));
        }

        private void arrangeAttemptAndProviderEventSaves() {

                when(attemptRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                when(providerEventRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));
        }

        private void arrangePaymentSave() {

                when(paymentRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));
        }

        @Test
        void successfulWebhookUpdatesAttemptAndPaymentAndEmitsEvent() {

                arrange();
                arrangeAttemptAndProviderEventSaves();
                arrangePaymentSave();

                service.process(webhook("evt-success", "SUCCESS"));

                assertEquals(
                                PaymentAttemptStatus.SUCCESS,
                                attempt.getStatus());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());

                assertEquals(
                                "provider-123",
                                payment.getProviderPaymentId());

                verify(attemptRepository).save(attempt);
                verify(paymentRepository).save(payment);

                verify(outboxEventService)
                                .savePaymentSucceededEvent(any());

                verify(paymentMetrics).recordPaymentSucceeded();

                verify(providerEventRepository)
                                .save(any(PaymentProviderEvent.class));

                verify(paymentMetrics).recordWebhookProcessed("payment");
        }

        @Test
        void failedWebhookUpdatesAttemptButKeepsParentPaymentPending() {

                arrange();
                arrangeAttemptAndProviderEventSaves();

                service.process(webhook("evt-failed", "FAILED"));

                assertEquals(
                                PaymentAttemptStatus.FAILED,
                                attempt.getStatus());

                assertEquals(
                                PaymentStatus.PENDING,
                                payment.getStatus());

                assertEquals(
                                "declined",
                                attempt.getFailureReason());

                verify(attemptRepository).save(attempt);

                verify(paymentRepository, never()).save(payment);

                verifyNoInteractions(outboxEventService);
        }

        @Test
        void duplicateWebhookIsIgnored() {

                when(providerEventRepository.existsById("evt-duplicate"))
                                .thenReturn(true);

                service.process(webhook("evt-duplicate", "SUCCESS"));

                verifyNoInteractions(
                                attemptRepository,
                                paymentRepository,
                                outboxEventService);

                verify(providerEventRepository, never()).save(any());

                verify(paymentMetrics).recordWebhookDuplicate("payment");
        }

        @Test
        void unknownProviderAttemptThrowsNotFound() {

                when(providerEventRepository.existsById(any()))
                                .thenReturn(false);

                when(attemptRepository.findByProviderPaymentIdForUpdate(
                                "provider-123"))
                                .thenReturn(Optional.empty());

                assertThrows(
                                org.apache.kafka.common.errors.ResourceNotFoundException.class,
                                () -> service.process(
                                                webhook("evt-unknown", "SUCCESS")));

                verify(paymentRepository, never()).save(any());
        }

        @Test
        void unsupportedProviderStatusThrows() {

                assertThrows(
                                IllegalOperationException.class,
                                () -> service.process(
                                                webhook("evt-pending", "PENDING")));

                verifyNoInteractions(attemptRepository, paymentRepository);
        }

        @Test
        void delayedFailureCannotDowngradeSuccessfulAttemptOrPayment() {

                attempt.setStatus(PaymentAttemptStatus.SUCCESS);
                payment.setStatus(PaymentStatus.SUCCESS);

                when(providerEventRepository.existsById(any()))
                                .thenReturn(false);

                when(attemptRepository.findByProviderPaymentIdForUpdate(
                                "provider-123"))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                when(providerEventRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                service.process(webhook("evt-again", "FAILED"));

                assertEquals(
                                PaymentAttemptStatus.SUCCESS,
                                attempt.getStatus());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());

                verify(paymentRepository, never()).save(any());

                verify(outboxEventService, never())
                                .savePaymentSucceededEvent(any());
        }

        @Test
        void successfulCaptureCanRecoverLegacyFailedParentPayment() {

                payment.setStatus(PaymentStatus.FAILED);

                when(providerEventRepository.existsById("evt-conflict"))
                                .thenReturn(false);

                when(attemptRepository.findByProviderPaymentIdForUpdate(
                                "provider-123"))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                when(attemptRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                when(paymentRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                when(providerEventRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                service.process(webhook("evt-conflict", "SUCCESS"));

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());

                assertEquals(
                                PaymentAttemptStatus.SUCCESS,
                                attempt.getStatus());

                verify(paymentRepository).save(payment);
                verify(providerEventRepository).save(any());

                verify(outboxEventService)
                                .savePaymentSucceededEvent(any());
        }

        @Test
        void webhookCannotMapNonFinalAttemptState() {

                assertThrows(
                                IllegalOperationException.class,
                                () -> service.process(
                                                webhook("evt-processing", "PROCESSING")));

                verifyNoInteractions(attemptRepository, paymentRepository);
        }

        @Test
        void lateCaptureAfterFailedAttemptTransitionsPaymentToSuccess() {

                arrange();
                arrangeAttemptAndProviderEventSaves();
                arrangePaymentSave();

                // First event: provider reports failure.
                service.process(webhook("evt-failed-first", "FAILED"));

                assertEquals(
                                PaymentAttemptStatus.FAILED,
                                attempt.getStatus());

                assertEquals(
                                PaymentStatus.PENDING,
                                payment.getStatus());

                verifyNoInteractions(outboxEventService);

                // Second event: provider reports successful capture.
                service.process(webhook("evt-late-capture", "SUCCESS"));

                assertEquals(
                                PaymentAttemptStatus.SUCCESS,
                                attempt.getStatus());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());

                verify(outboxEventService, times(1))
                                .savePaymentSucceededEvent(any());

                verify(paymentMetrics, times(1))
                                .recordPaymentSucceeded();
        }

        @Test
        void delayedFailureAfterSuccessDoesNotDowngradePayment() {

                arrange();
                when(providerEventRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                service.process(webhook("evt-success-first", "SUCCESS"));

                service.process(webhook("evt-delayed-failure", "FAILED"));

                assertEquals(
                                PaymentAttemptStatus.SUCCESS,
                                attempt.getStatus());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());

                verify(outboxEventService, times(1))
                                .savePaymentSucceededEvent(any());

                verify(paymentMetrics, times(1))
                                .recordPaymentSucceeded();
        }

        @Test
        void webhookCanResolveAttemptByOrderBeforeCheckoutVerificationAttachedPaymentId() {

                attempt.setProviderPaymentId(null);
                attempt.setProviderOrderId("order-123");

                when(providerEventRepository.existsById(any()))
                                .thenReturn(false);

                when(attemptRepository.findByProviderPaymentIdForUpdate(
                                "provider-123"))
                                .thenReturn(Optional.empty());

                when(attemptRepository.findByProviderOrderIdForUpdate(
                                "order-123"))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                when(attemptRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                when(paymentRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                when(providerEventRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                service.process(new PaymentProviderWebhook(
                                "provider-123",
                                "idem-123",
                                "SUCCESS",
                                "evt-order-fallback",
                                null,
                                "order-123"));

                assertEquals(
                                "provider-123",
                                attempt.getProviderPaymentId());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());
        }

        @Test
        void rejectsWebhookAmountMismatch() {

                arrange();

                PaymentProviderWebhook mismatched = new PaymentProviderWebhook(
                                "provider-123",
                                "idem-123",
                                "SUCCESS",
                                "evt-amount-mismatch",
                                null,
                                "order-123",
                                9999L,
                                "INR");

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.process(mismatched));

                verify(paymentRepository, never()).save(any());
                verify(providerEventRepository, never()).save(any());
        }

        @Test
        void rejectsWebhookCurrencyMismatch() {

                arrange();

                PaymentProviderWebhook mismatched = new PaymentProviderWebhook(
                                "provider-123",
                                "idem-123",
                                "SUCCESS",
                                "evt-currency-mismatch",
                                null,
                                "order-123",
                                10000L,
                                "USD");

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.process(mismatched));

                verify(paymentRepository, never()).save(any());
                verify(providerEventRepository, never()).save(any());
        }
}