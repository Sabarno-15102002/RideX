package com.ridex.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.repository.PaymentAttemptRepository;
import com.ridex.payment.repository.PaymentRepository;

@ExtendWith(MockitoExtension.class)
class PaymentAttemptFinalizationServiceTest {

        @Mock
        PaymentAttemptRepository attemptRepository;

        @Mock
        PaymentRepository paymentRepository;

        @InjectMocks
        PaymentAttemptFinalizationService service;

        private UUID paymentId;
        private UUID attemptId;
        private Payment payment;
        private PaymentAttempt attempt;

        @BeforeEach
        void setUp() {

                paymentId = UUID.randomUUID();
                attemptId = UUID.randomUUID();

                payment = new Payment();
                payment.setId(paymentId);
                payment.setTripId(UUID.randomUUID());
                payment.setRiderId(UUID.randomUUID());
                payment.setAmount(new BigDecimal("125.50"));
                payment.setCurrency("INR");
                payment.setStatus(PaymentStatus.PENDING);

                attempt = new PaymentAttempt(
                                attemptId,
                                paymentId,
                                1,
                                "attempt-1",
                                PaymentAttemptStatus.PROCESSING,
                                Instant.now(),
                                Instant.now());

                attempt.setAmount(new BigDecimal("125.50"));
                attempt.setCurrency("INR");
                attempt.setProviderOrderId("order_test123");
        }

        @Test
        void attachesProviderPaymentIdToAttemptOnlyUntilWebhookConfirmsCapture() {

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                when(attemptRepository.save(attempt)).thenReturn(attempt);

                PaymentAttempt result = service.attachProviderPayment(
                                paymentId,
                                attemptId,
                                "pay_test123");

                assertSame(attempt, result);
                assertEquals("pay_test123", attempt.getProviderPaymentId());

                // Parent payment must not receive the provider payment ID yet.
                assertNull(payment.getProviderPaymentId());

                verify(attemptRepository).save(attempt);
                verify(paymentRepository, never()).save(any());
        }

        @Test
        void allowsIdempotentAttachmentOfSameProviderPaymentId() {

                attempt.setProviderPaymentId("pay_test123");

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                when(attemptRepository.save(attempt)).thenReturn(attempt);

                PaymentAttempt result = service.attachProviderPayment(
                                paymentId,
                                attemptId,
                                "pay_test123");

                assertEquals("pay_test123", result.getProviderPaymentId());
        }

        @Test
        void rejectsUnknownAttempt() {

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.empty());

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> service.attachProviderPayment(
                                                paymentId,
                                                attemptId,
                                                "pay_test123"));

                verifyNoInteractions(paymentRepository);
        }

        @Test
        void rejectsAttemptBelongingToAnotherPayment() {

                attempt.setPaymentId(UUID.randomUUID());

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.of(attempt));

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.attachProviderPayment(
                                                paymentId,
                                                attemptId,
                                                "pay_test123"));

                verifyNoInteractions(paymentRepository);
        }

        @Test
        void rejectsWhenPaymentDoesNotExist() {

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.empty());

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> service.attachProviderPayment(
                                                paymentId,
                                                attemptId,
                                                "pay_test123"));
        }

        @Test
        void rejectsAttemptThatIsNotProcessing() {

                attempt.setStatus(PaymentAttemptStatus.FAILED);

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.attachProviderPayment(
                                                paymentId,
                                                attemptId,
                                                "pay_test123"));

                verify(attemptRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());
        }

        @Test
        void rejectsPaymentThatIsNotPending() {

                payment.setStatus(PaymentStatus.SUCCESS);

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.attachProviderPayment(
                                                paymentId,
                                                attemptId,
                                                "pay_test123"));

                verify(attemptRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());
        }

        @Test
        void rejectsDifferentProviderPaymentAlreadyAttachedToAttempt() {

                attempt.setProviderPaymentId("pay_existing");

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.attachProviderPayment(
                                                paymentId,
                                                attemptId,
                                                "pay_different"));
        }

        @Test
        void rejectsProviderPaymentAlreadyAssociatedWithAnotherAttempt() {

                when(attemptRepository.findByIdForUpdate(attemptId))
                                .thenReturn(Optional.of(attempt));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));

                when(attemptRepository.existsByProviderPaymentId("pay_test123"))
                                .thenReturn(true);

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.attachProviderPayment(
                                                paymentId,
                                                attemptId,
                                                "pay_test123"));
        }
}