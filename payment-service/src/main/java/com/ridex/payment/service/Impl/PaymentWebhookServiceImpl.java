package com.ridex.payment.service.Impl;

import java.time.Instant;
import java.util.UUID;

import org.apache.kafka.common.errors.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentProviderWebhook;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.entity.PaymentProviderEvent;
import com.ridex.payment.event.PaymentSucceededEvent;
import com.ridex.payment.exception.IllegalOperationException;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.repository.PaymentAttemptRepository;
import com.ridex.payment.repository.PaymentProviderEventRepository;
import com.ridex.payment.repository.PaymentRepository;
import com.ridex.payment.service.PaymentWebhookService;
import com.ridex.payment.service.util.OutboxEventService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PaymentWebhookServiceImpl
                implements PaymentWebhookService {

        private final PaymentProviderEventRepository paymentProviderEventRepository;
        private final PaymentRepository paymentRepository;
        private final PaymentAttemptRepository paymentAttemptRepository;
        private final OutboxEventService outboxEventService;
        private final PaymentMetrics paymentMetrics;

        @Override
        @Transactional
        public void process(PaymentProviderWebhook webhook) {

                long startedAt = System.nanoTime();

                try {

                        processInternal(webhook);

                        paymentMetrics.recordWebhookProcessed("payment");

                } catch (RuntimeException ex) {

                        paymentMetrics.recordWebhookFailed("payment");
                        throw ex;

                } finally {

                        paymentMetrics.recordWebhookProcessingDuration(
                                        "payment",
                                        System.nanoTime() - startedAt);
                }
        }

        private void processInternal(PaymentProviderWebhook webhook) {
                if (webhook.eventId() == null || webhook.eventId().isBlank()) {
                        throw new IllegalOperationException(
                                        "Provider event ID is required");
                }

                // 1. Ignore an already processed provider event.
                if (paymentProviderEventRepository.existsById(webhook.eventId())) {
                        paymentMetrics.recordWebhookDuplicate("payment");
                        return;
                }

                // 2. Validate provider status before looking up the attempt.
                PaymentAttemptStatus target = mapAttemptStatus(webhook.status());

                // 3. Find and lock the matching attempt.
                PaymentAttempt attempt = findAndLockAttempt(webhook);

                // 4. Lock its parent payment.
                Payment payment = paymentRepository
                                .findByIdForUpdate(attempt.getPaymentId())
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment not found: " + attempt.getPaymentId()));

                // 5. Validate provider IDs, amount and currency.
                validateAssociation(attempt, webhook);

                if (attempt.getProviderPaymentId() == null) {
                        attempt.setProviderPaymentId(webhook.providerPaymentId());
                }

                Instant now = Instant.now();

                boolean applyAttemptTransition = shouldApplyAttemptTransition(attempt.getStatus(), target);

                boolean paymentWasSuccessful = payment.getStatus() == PaymentStatus.SUCCESS;

                // 5. Update the attempt.
                if (applyAttemptTransition) {

                        attempt.setStatus(target);

                        if (target == PaymentAttemptStatus.FAILED) {
                                attempt.setFailureReason(webhook.failureReason());
                        } else {
                                attempt.setFailureReason(null);
                        }

                        attempt.setUpdatedAt(now);

                        paymentAttemptRepository.save(attempt);
                }

                // 6. A failed attempt does not permanently fail the parent payment.
                if (target == PaymentAttemptStatus.SUCCESS && !paymentWasSuccessful) {

                        if (payment.getStatus() == PaymentStatus.REFUNDED) {
                                throw new InvalidPaymentStateException(
                                                "A refunded payment cannot transition back to success");
                        }

                        payment.setStatus(PaymentStatus.SUCCESS);
                        payment.setProviderPaymentId(webhook.providerPaymentId());
                        payment.setUpdatedAt(now);

                        paymentRepository.save(payment);

                        // 7. Publish the domain event through the transactional outbox.
                        PaymentSucceededEvent event = new PaymentSucceededEvent(
                                        UUID.randomUUID(),
                                        payment.getId(),
                                        payment.getTripId(),
                                        payment.getRiderId(),
                                        payment.getAmount(),
                                        payment.getCurrency(),
                                        now);

                        paymentMetrics.recordPaymentSucceeded();

                        if (payment.getCreatedAt() != null) {
                                paymentMetrics.recordPaymentProcessingDuration(
                                                now.toEpochMilli()
                                                                - payment.getCreatedAt().toEpochMilli());
                        }

                        outboxEventService.savePaymentSucceededEvent(event);
                }

                // A repeated success event must not publish another success event.
                // A delayed failure event must not downgrade a successful payment.

                // 8. Record the provider event in the same DB transaction.
                PaymentProviderEvent providerEvent = new PaymentProviderEvent(
                                webhook.eventId(),
                                webhook.providerPaymentId(),
                                webhook.status(),
                                now);

                providerEvent.setProcessedAt(now);

                paymentProviderEventRepository.save(providerEvent);
        }

        private PaymentAttempt findAndLockAttempt(
                        PaymentProviderWebhook webhook) {

                PaymentAttempt attempt = null;

                if (webhook.providerPaymentId() != null
                                && !webhook.providerPaymentId().isBlank()) {

                        attempt = paymentAttemptRepository
                                        .findByProviderPaymentIdForUpdate(
                                                        webhook.providerPaymentId())
                                        .orElse(null);
                }

                if (attempt == null
                                && webhook.providerOrderId() != null
                                && !webhook.providerOrderId().isBlank()) {

                        attempt = paymentAttemptRepository
                                        .findByProviderOrderIdForUpdate(
                                                        webhook.providerOrderId())
                                        .orElse(null);
                }

                if (attempt == null) {
                        throw new ResourceNotFoundException(
                                        "Payment attempt not found for provider payment/order: "
                                                        + webhook.providerPaymentId()
                                                        + "/"
                                                        + webhook.providerOrderId());
                }

                return attempt;
        }

        private void validateAssociation(
                        PaymentAttempt attempt,
                        PaymentProviderWebhook webhook) {

                if (webhook.providerOrderId() != null
                                && !webhook.providerOrderId().equals(
                                                attempt.getProviderOrderId())) {

                        throw new InvalidPaymentStateException(
                                        "Webhook order ID does not match payment attempt");
                }

                if (attempt.getProviderPaymentId() != null
                                && !attempt.getProviderPaymentId().equals(
                                                webhook.providerPaymentId())) {

                        throw new InvalidPaymentStateException(
                                        "Webhook payment ID does not match payment attempt");
                }

                if (webhook.amountPaise() != null) {

                        long expectedAmountPaise = attempt.getAmount()
                                        .movePointRight(2)
                                        .longValueExact();

                        if (webhook.amountPaise() != expectedAmountPaise) {
                                throw new InvalidPaymentStateException(
                                                "Webhook amount does not match payment attempt");
                        }
                }

                if (webhook.currency() != null
                                && !webhook.currency().equalsIgnoreCase(
                                                attempt.getCurrency())) {

                        throw new InvalidPaymentStateException(
                                        "Webhook currency does not match payment attempt");
                }
        }

        private PaymentAttemptStatus mapAttemptStatus(String providerStatus) {

                if (providerStatus == null) {
                        throw new IllegalOperationException(
                                        "Provider status is required");
                }

                return switch (providerStatus.toUpperCase()) {
                        case "SUCCESS" -> PaymentAttemptStatus.SUCCESS;
                        case "FAILED" -> PaymentAttemptStatus.FAILED;
                        default -> throw new IllegalOperationException(
                                        "Unsupported provider status: " + providerStatus);
                };
        }

        private boolean shouldApplyAttemptTransition(
                        PaymentAttemptStatus current,
                        PaymentAttemptStatus target) {

                return switch (current) {

                        case CREATED ->
                                target == PaymentAttemptStatus.PROCESSING
                                                || target == PaymentAttemptStatus.SUCCESS
                                                || target == PaymentAttemptStatus.FAILED;

                        case PROCESSING -> true;

                        // A late capture can recover a failed attempt.
                        case FAILED -> target == PaymentAttemptStatus.SUCCESS;

                        // A successful attempt cannot be downgraded.
                        case SUCCESS -> false;
                };
        }
}