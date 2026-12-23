package com.ridex.payment.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PaymentAttemptPreparationService {

        private final PaymentRepository paymentRepository;
        private final PaymentAttemptRepository paymentAttemptRepository;
        private final RiderIdentityService riderIdentityService;

        @Transactional
        public PaymentAttemptContext prepare(
                        UUID paymentId,
                        PaymentMethod paymentMethod) {

                UUID userId = SecurityUtils.getCurrentUserId();
                UUID riderId = riderIdentityService.getRiderIdByUserId(userId);

                Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment not found: " + paymentId));

                if (!payment.getRiderId().equals(riderId)) {
                        throw new ResourceNotFoundException(
                                        "Payment not found: " + paymentId);
                }

                if (payment.getStatus() != PaymentStatus.PENDING) {
                        throw new InvalidPaymentStateException(
                                        "Payment cannot be initiated from status "
                                                        + payment.getStatus());
                }

                PaymentAttempt previous = paymentAttemptRepository
                                .findTopByPaymentIdOrderByAttemptNumberDesc(paymentId)
                                .orElse(null);

                if (previous != null
                                && (previous.getStatus() == PaymentAttemptStatus.PROCESSING
                                                || previous.getStatus() == PaymentAttemptStatus.CREATED)) {

                        if (previous.getProviderOrderId() == null) {
                                throw new InvalidPaymentStateException(
                                                "A payment attempt is already being processed. "
                                                                + "Its provider outcome must be reconciled before retrying.");
                        }

                        if (previous.getPaymentMethod() != paymentMethod) {
                                throw new InvalidPaymentStateException(
                                                "An active payment attempt already exists with another payment method.");
                        }

                        // Reuse the existing attempt/order instead of creating a duplicate.
                        return new PaymentAttemptContext(payment, previous);
                }

                int attemptNumber = previous == null
                                ? 1
                                : previous.getAttemptNumber() + 1;

                Instant now = Instant.now();

                payment.setPaymentMethod(paymentMethod);
                payment.setUpdatedAt(now);
                paymentRepository.save(payment);

                PaymentAttempt attempt = new PaymentAttempt();
                attempt.setId(UUID.randomUUID());
                attempt.setPaymentId(paymentId);
                attempt.setAttemptNumber(attemptNumber);
                attempt.setIdempotencyKey(
                                "payment:" + paymentId + ":attempt:" + attemptNumber);
                attempt.setAmount(payment.getAmount());
                attempt.setCurrency(payment.getCurrency());
                attempt.setPaymentMethod(paymentMethod);
                attempt.setStatus(PaymentAttemptStatus.PROCESSING);
                attempt.setCreatedAt(now);
                attempt.setUpdatedAt(now);

                paymentAttemptRepository.save(attempt);

                return new PaymentAttemptContext(payment, attempt);
        }

        @Transactional
        public PaymentAttemptContext prepareForVerification(
                        UUID paymentId,
                        UUID attemptId,
                        String providerOrderId) {

                UUID userId = SecurityUtils.getCurrentUserId();
                UUID riderId = riderIdentityService.getRiderIdByUserId(userId);

                Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment not found: " + paymentId));

                if (!payment.getRiderId().equals(riderId)) {
                        throw new ResourceNotFoundException(
                                        "Payment not found: " + paymentId);
                }

                PaymentAttempt attempt = paymentAttemptRepository.findByIdForUpdate(attemptId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment attempt not found: " + attemptId));

                if (!attempt.getPaymentId().equals(paymentId)) {
                        throw new ResourceNotFoundException(
                                        "Payment attempt not found: " + attemptId);
                }

                if (payment.getStatus() != PaymentStatus.PENDING
                                || attempt.getStatus() != PaymentAttemptStatus.PROCESSING) {

                        throw new InvalidPaymentStateException(
                                        "Payment attempt is not eligible for verification");
                }

                if (attempt.getProviderOrderId() == null
                                || !attempt.getProviderOrderId().equals(providerOrderId)) {

                        throw new InvalidPaymentStateException(
                                        "Provider order ID does not match the payment attempt");
                }

                return new PaymentAttemptContext(payment, attempt);
        }
}