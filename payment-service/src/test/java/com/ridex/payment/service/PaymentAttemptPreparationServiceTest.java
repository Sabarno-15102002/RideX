package com.ridex.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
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
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.payment.config.SecurityUtils;
import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentMethod;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.repository.PaymentAttemptRepository;
import com.ridex.payment.repository.PaymentRepository;

@ExtendWith(MockitoExtension.class)
class PaymentAttemptPreparationServiceTest {

        @Mock
        PaymentRepository paymentRepository;

        @Mock
        PaymentAttemptRepository paymentAttemptRepository;

        @Mock
        RiderIdentityService riderIdentityService;

        @InjectMocks
        PaymentAttemptPreparationService service;

        UUID paymentId;
        UUID riderId;
        UUID userId;
        Payment payment;

        @BeforeEach
        void setUp() {
                paymentId = UUID.randomUUID();
                riderId = UUID.randomUUID();
                userId = UUID.randomUUID();

                payment = new Payment();
                payment.setId(paymentId);
                payment.setRiderId(riderId);
                payment.setTripId(UUID.randomUUID());
                payment.setAmount(new BigDecimal("125.50"));
                payment.setCurrency("INR");
                payment.setStatus(PaymentStatus.PENDING);
                payment.setCreatedAt(Instant.now());
                payment.setUpdatedAt(Instant.now());
        }

        @Test
        void createsFirstAttemptWithCorrectSnapshot() {

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId)
                                        .thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId))
                                        .thenReturn(riderId);

                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));

                        when(paymentAttemptRepository
                                        .findTopByPaymentIdOrderByAttemptNumberDesc(paymentId))
                                        .thenReturn(Optional.empty());

                        when(paymentRepository.save(any(Payment.class)))
                                        .thenAnswer(invocation -> invocation.getArgument(0));

                        when(paymentAttemptRepository.save(any(PaymentAttempt.class)))
                                        .thenAnswer(invocation -> invocation.getArgument(0));

                        PaymentAttemptContext context = service.prepare(paymentId, PaymentMethod.CARD);

                        assertNotNull(context);
                        assertEquals(payment, context.payment());

                        PaymentAttempt attempt = context.attempt();

                        assertNotNull(attempt.getId());
                        assertEquals(paymentId, attempt.getPaymentId());
                        assertEquals(1, attempt.getAttemptNumber());
                        assertEquals(
                                        "payment:" + paymentId + ":attempt:1",
                                        attempt.getIdempotencyKey());
                        assertEquals(new BigDecimal("125.50"), attempt.getAmount());
                        assertEquals("INR", attempt.getCurrency());
                        assertEquals(PaymentMethod.CARD, attempt.getPaymentMethod());
                        assertEquals(PaymentAttemptStatus.PROCESSING, attempt.getStatus());

                        verify(paymentRepository).save(payment);
                        verify(paymentAttemptRepository).save(attempt);
                }
        }

        @Test
        void incrementsAttemptNumberAfterPreviousFailedAttempt() {

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        PaymentAttempt previous = new PaymentAttempt();
                        previous.setAttemptNumber(2);
                        previous.setStatus(PaymentAttemptStatus.FAILED);

                        security.when(SecurityUtils::getCurrentUserId)
                                        .thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId))
                                        .thenReturn(riderId);

                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));

                        when(paymentAttemptRepository
                                        .findTopByPaymentIdOrderByAttemptNumberDesc(paymentId))
                                        .thenReturn(Optional.of(previous));

                        when(paymentRepository.save(any(Payment.class)))
                                        .thenAnswer(invocation -> invocation.getArgument(0));

                        when(paymentAttemptRepository.save(any(PaymentAttempt.class)))
                                        .thenAnswer(invocation -> invocation.getArgument(0));

                        PaymentAttemptContext context = service.prepare(paymentId, PaymentMethod.UPI);

                        PaymentAttempt savedAttempt = context.attempt();

                        assertEquals(3, savedAttempt.getAttemptNumber());
                        assertEquals(
                                        "payment:" + paymentId + ":attempt:3",
                                        savedAttempt.getIdempotencyKey());
                        assertEquals(PaymentMethod.UPI, savedAttempt.getPaymentMethod());
                        assertEquals(PaymentAttemptStatus.PROCESSING, savedAttempt.getStatus());

                        verify(paymentAttemptRepository).save(savedAttempt);
                }
        }

        @Test
        void rejectsPaymentOwnedByAnotherRider() {

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId)
                                        .thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId))
                                        .thenReturn(UUID.randomUUID());

                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));

                        assertThrows(
                                        ResourceNotFoundException.class,
                                        () -> service.prepare(paymentId, PaymentMethod.CARD));

                        verify(paymentAttemptRepository, never()).save(any());
                }
        }

        @Test
        void rejectsNonPendingPayment() {

                payment.setStatus(PaymentStatus.FAILED);

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId)
                                        .thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId))
                                        .thenReturn(riderId);

                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));

                        assertThrows(
                                        InvalidPaymentStateException.class,
                                        () -> service.prepare(paymentId, PaymentMethod.CARD));

                        verify(paymentAttemptRepository, never()).save(any());
                }
        }

        @Test
        void throwsWhenPaymentDoesNotExist() {

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId)
                                        .thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId))
                                        .thenReturn(riderId);

                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.empty());

                        assertThrows(
                                        ResourceNotFoundException.class,
                                        () -> service.prepare(paymentId, PaymentMethod.CARD));

                        verify(paymentAttemptRepository, never()).save(any());
                }
        }

        @Test
        void preparesExistingAttemptForVerification() {

                UUID attemptId = UUID.randomUUID();
                PaymentAttempt attempt = new PaymentAttempt();
                attempt.setId(attemptId);
                attempt.setPaymentId(paymentId);
                attempt.setAttemptNumber(1);
                attempt.setIdempotencyKey("attempt-1");
                attempt.setAmount(new BigDecimal("125.50"));
                attempt.setCurrency("INR");
                attempt.setPaymentMethod(PaymentMethod.CARD);
                attempt.setProviderOrderId("order_test123");
                attempt.setStatus(PaymentAttemptStatus.PROCESSING);

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId).thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId)).thenReturn(riderId);
                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));
                        when(paymentAttemptRepository.findByIdForUpdate(attemptId))
                                        .thenReturn(Optional.of(attempt));

                        PaymentAttemptContext result = service.prepareForVerification(
                                        paymentId,
                                        attemptId,
                                        "order_test123");

                        assertSame(payment, result.payment());
                        assertSame(attempt, result.attempt());

                        verify(paymentRepository).findByIdForUpdate(paymentId);
                        verify(paymentAttemptRepository).findByIdForUpdate(attemptId);
                }
        }

        @Test
        void rejectsVerificationWhenPaymentBelongsToAnotherRider() {

                UUID attemptId = UUID.randomUUID();

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId).thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId))
                                        .thenReturn(UUID.randomUUID());

                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));

                        assertThrows(
                                        ResourceNotFoundException.class,
                                        () -> service.prepareForVerification(
                                                        paymentId,
                                                        attemptId,
                                                        "order_test123"));

                        verifyNoInteractions(paymentAttemptRepository);
                }
        }

        @Test
        void rejectsVerificationWhenAttemptDoesNotExist() {

                UUID attemptId = UUID.randomUUID();

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId).thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId)).thenReturn(riderId);
                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));
                        when(paymentAttemptRepository.findByIdForUpdate(attemptId))
                                        .thenReturn(Optional.empty());

                        assertThrows(
                                        ResourceNotFoundException.class,
                                        () -> service.prepareForVerification(
                                                        paymentId,
                                                        attemptId,
                                                        "order_test123"));
                }
        }

        @Test
        void rejectsAttemptThatBelongsToAnotherPayment() {

                UUID attemptId = UUID.randomUUID();

                PaymentAttempt attempt = new PaymentAttempt();
                attempt.setId(attemptId);
                attempt.setPaymentId(UUID.randomUUID());
                attempt.setStatus(PaymentAttemptStatus.PROCESSING);
                attempt.setProviderOrderId("order_test123");

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId).thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId)).thenReturn(riderId);
                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));
                        when(paymentAttemptRepository.findByIdForUpdate(attemptId))
                                        .thenReturn(Optional.of(attempt));

                        assertThrows(
                                        ResourceNotFoundException.class,
                                        () -> service.prepareForVerification(
                                                        paymentId,
                                                        attemptId,
                                                        "order_test123"));
                }
        }

        @Test
        void rejectsMismatchedProviderOrderId() {

                UUID attemptId = UUID.randomUUID();

                PaymentAttempt attempt = new PaymentAttempt();
                attempt.setId(attemptId);
                attempt.setPaymentId(paymentId);
                attempt.setStatus(PaymentAttemptStatus.PROCESSING);
                attempt.setProviderOrderId("order_correct");

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId).thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId)).thenReturn(riderId);
                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));
                        when(paymentAttemptRepository.findByIdForUpdate(attemptId))
                                        .thenReturn(Optional.of(attempt));

                        assertThrows(
                                        InvalidPaymentStateException.class,
                                        () -> service.prepareForVerification(
                                                        paymentId,
                                                        attemptId,
                                                        "order_wrong"));
                }
        }

        @Test
        void rejectsVerificationForNonPendingPayment() {

                UUID attemptId = UUID.randomUUID();

                payment.setRiderId(riderId);
                payment.setStatus(PaymentStatus.FAILED);

                PaymentAttempt attempt = new PaymentAttempt();
                attempt.setId(attemptId);
                attempt.setPaymentId(paymentId);
                attempt.setStatus(PaymentAttemptStatus.PROCESSING);
                attempt.setProviderOrderId("order_test123");

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId)
                                        .thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId))
                                        .thenReturn(riderId);

                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));

                        when(paymentAttemptRepository.findByIdForUpdate(attemptId))
                                        .thenReturn(Optional.of(attempt));

                        assertThrows(
                                        InvalidPaymentStateException.class,
                                        () -> service.prepareForVerification(
                                                        paymentId,
                                                        attemptId,
                                                        "order_test123"));

                        verify(paymentRepository).findByIdForUpdate(paymentId);
                        verify(paymentAttemptRepository).findByIdForUpdate(attemptId);
                }
        }

        @Test
        void rejectsVerificationForAttemptNotInProcessingState() {

                UUID attemptId = UUID.randomUUID();

                PaymentAttempt attempt = new PaymentAttempt();
                attempt.setId(attemptId);
                attempt.setPaymentId(paymentId);
                attempt.setStatus(PaymentAttemptStatus.FAILED);
                attempt.setProviderOrderId("order_test123");

                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {

                        security.when(SecurityUtils::getCurrentUserId).thenReturn(userId);

                        when(riderIdentityService.getRiderIdByUserId(userId)).thenReturn(riderId);
                        when(paymentRepository.findByIdForUpdate(paymentId))
                                        .thenReturn(Optional.of(payment));
                        when(paymentAttemptRepository.findByIdForUpdate(attemptId))
                                        .thenReturn(Optional.of(attempt));

                        assertThrows(
                                        InvalidPaymentStateException.class,
                                        () -> service.prepareForVerification(
                                                        paymentId,
                                                        attemptId,
                                                        "order_test123"));
                }
        }

}
