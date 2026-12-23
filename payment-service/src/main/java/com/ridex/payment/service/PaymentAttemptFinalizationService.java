package com.ridex.payment.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.payment.dto.PaymentAttemptStatus;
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
public class PaymentAttemptFinalizationService {

        private final PaymentAttemptRepository paymentAttemptRepository;
        private final PaymentRepository paymentRepository;

        @Transactional
        public PaymentAttempt attachProviderOrder(
                        UUID attemptId,
                        String providerOrderId) {

                PaymentAttempt attempt = paymentAttemptRepository
                                .findByIdForUpdate(attemptId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment attempt not found: " + attemptId));

                if (attempt.getProviderOrderId() != null) {
                        if (!attempt.getProviderOrderId().equals(providerOrderId)) {
                                throw new InvalidPaymentStateException(
                                                "A different provider order is already attached to this attempt.");
                        }
                        return attempt;
                }

                if (attempt.getStatus() == PaymentAttemptStatus.FAILED
                                || attempt.getStatus() == PaymentAttemptStatus.SUCCESS) {
                        throw new InvalidPaymentStateException(
                                        "Cannot attach an order to a completed payment attempt.");
                }

                if (paymentAttemptRepository.existsByProviderOrderId(providerOrderId)) {
                        throw new InvalidPaymentStateException(
                                        "Provider order is already associated with another attempt.");
                }

                attempt.setProviderOrderId(providerOrderId);
                attempt.setUpdatedAt(Instant.now());

                return paymentAttemptRepository.save(attempt);
        }

        @Transactional
        public PaymentAttempt attachProviderPayment(
                        UUID paymentId,
                        UUID attemptId,
                        String providerPaymentId) {

                PaymentAttempt attempt = paymentAttemptRepository
                                .findByIdForUpdate(attemptId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment attempt not found: " + attemptId));

                if (!attempt.getPaymentId().equals(paymentId)) {
                        throw new InvalidPaymentStateException(
                                        "Payment attempt does not belong to this payment");
                }

                Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment not found: " + paymentId));

                if (attempt.getStatus() != PaymentAttemptStatus.PROCESSING
                                || payment.getStatus() != PaymentStatus.PENDING) {
                        throw new InvalidPaymentStateException(
                                        "Payment is no longer eligible for verification");
                }

                if (attempt.getProviderPaymentId() != null
                                && !attempt.getProviderPaymentId().equals(providerPaymentId)) {
                        throw new InvalidPaymentStateException(
                                        "A different provider payment is already attached");
                }

                if (paymentAttemptRepository.existsByProviderPaymentId(providerPaymentId)
                                && !providerPaymentId.equals(attempt.getProviderPaymentId())) {
                        throw new InvalidPaymentStateException(
                                        "Provider payment ID is already associated with another attempt");
                }

                // Store the provider payment ID only on the individual attempt.
                // The parent Payment is updated after trusted webhook capture.
                attempt.setProviderPaymentId(providerPaymentId);
                attempt.setUpdatedAt(Instant.now());

                return paymentAttemptRepository.save(attempt);
        }
}