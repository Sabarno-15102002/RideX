
package com.ridex.payment.service;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentRefundStatus;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.dto.response.PaymentRefundResponse;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentRefund;
import com.ridex.payment.event.PaymentRefundedEvent;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.exception.PaymentProviderException;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.gateway.GatewayRefund;
import com.ridex.payment.repository.PaymentRefundRepository;
import com.ridex.payment.repository.PaymentRepository;
import com.ridex.payment.service.util.OutboxEventService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RefundFinalizationService {

        private final PaymentRepository paymentRepository;
        private final PaymentRefundRepository refundRepository;
        private final OutboxEventService outboxEventService;
        private final PaymentMetrics paymentMetrics;

        /*
         * Existing method.
         *
         * Used when RideX initiates a refund and receives
         * a response from the payment provider.
         */
        @Transactional
        public PaymentRefundResponse finalizeRefund(
                        UUID refundId,
                        GatewayRefund gatewayRefund) {

                PaymentRefund refund = refundRepository.findByIdForUpdate(refundId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Refund not found: " + refundId));

                return finalizeLockedRefund(refund, gatewayRefund);
        }

        /*
         * New method.
         *
         * Used when Razorpay sends an asynchronous refund webhook.
         *
         * Razorpay provides its payment ID, so we use that ID
         * to find our existing refund record.
         */
        @Transactional
        public PaymentRefundResponse finalizeRefundByProviderPaymentId(
                        GatewayRefund gatewayRefund) {

                if (gatewayRefund == null
                                || gatewayRefund.paymentId() == null
                                || gatewayRefund.paymentId().isBlank()) {

                        throw new PaymentProviderException(
                                        "Refund webhook is missing provider payment ID");
                }

                PaymentRefund refund = refundRepository
                                .findByProviderPaymentIdForUpdate(gatewayRefund.paymentId())
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Refund not found for provider payment: "
                                                                + gatewayRefund.paymentId()));

                return finalizeLockedRefund(refund, gatewayRefund);
        }

        /*
         * Common refund-finalization logic.
         *
         * Both finalizeRefund() and
         * finalizeRefundByProviderPaymentId() call this method.
         */
        private PaymentRefundResponse finalizeLockedRefund(
                        PaymentRefund refund,
                        GatewayRefund gatewayRefund) {

                Payment payment = paymentRepository.findByIdForUpdate(refund.getPaymentId())
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment not found: " + refund.getPaymentId()));

                validateGatewayResponse(refund, gatewayRefund);

                PaymentRefundStatus newStatus = mapStatus(gatewayRefund.status());

                // Make sure this refund is not associated with another
                // Razorpay refund ID.
                if (refund.getProviderRefundId() != null
                                && !refund.getProviderRefundId().equals(gatewayRefund.refundId())) {

                        throw new InvalidPaymentStateException(
                                        "Refund is already associated with a different provider refund ID");
                }

                // Once processed, don't allow an older webhook to
                // change the refund status.
                if (refund.getStatus() == PaymentRefundStatus.PROCESSED
                                && newStatus != PaymentRefundStatus.PROCESSED) {

                        return toResponse(refund, payment);
                }

                // Prevent an older PENDING event from reverting a failed refund.
                if (refund.getStatus() == PaymentRefundStatus.FAILED
                                && newStatus == PaymentRefundStatus.PENDING) {

                        return toResponse(refund, payment);
                }

                boolean newlyProcessed = refund.getStatus() != PaymentRefundStatus.PROCESSED
                                && newStatus == PaymentRefundStatus.PROCESSED;

                Instant now = Instant.now();

                // Update refund information.
                refund.setProviderRefundId(gatewayRefund.refundId());
                refund.setStatus(newStatus);

                refund.setFailureReason(
                                newStatus == PaymentRefundStatus.FAILED
                                                ? (gatewayRefund.failureReason() == null
                                                                || gatewayRefund.failureReason().isBlank()
                                                                                ? "Refund rejected by payment provider"
                                                                                : gatewayRefund.failureReason())
                                                : null);

                refund.setUpdatedAt(now);

                // Update payment status according to refund status.
                if (newStatus == PaymentRefundStatus.PROCESSED) {

                        payment.setStatus(PaymentStatus.REFUNDED);

                } else if (newStatus == PaymentRefundStatus.FAILED) {

                        // Refund failed, so the original payment remains successful.
                        payment.setStatus(PaymentStatus.SUCCESS);

                } else {

                        payment.setStatus(PaymentStatus.REFUND_PENDING);
                }

                payment.setUpdatedAt(now);

                // Persist refund and payment changes.
                refundRepository.save(refund);
                paymentRepository.save(payment);

                /*
                 * Publish the refund event only when the refund
                 * transitions to PROCESSED for the first time.
                 *
                 * Existing transactional outbox implementation is reused.
                 */
                if (newlyProcessed) {

                        PaymentRefundedEvent event = new PaymentRefundedEvent(
                                        UUID.randomUUID(),
                                        payment.getId(),
                                        payment.getTripId(),
                                        payment.getRiderId(),
                                        refund.getAmount(),
                                        refund.getCurrency(),
                                        now);

                        outboxEventService.savePaymentRefundedEvent(event);

                        paymentMetrics.recordPaymentRefunded();

                        paymentMetrics.recordPaymentProcessingDuration(
                                        now.toEpochMilli()
                                                        - payment.getCreatedAt().toEpochMilli());
                }

                return toResponse(refund, payment);
        }

        private void validateGatewayResponse(
                        PaymentRefund refund,
                        GatewayRefund gatewayRefund) {

                if (gatewayRefund == null
                                || gatewayRefund.refundId() == null
                                || gatewayRefund.refundId().isBlank()
                                || gatewayRefund.paymentId() == null
                                || !refund.getProviderPaymentId().equals(
                                                gatewayRefund.paymentId())) {

                        throw new PaymentProviderException(
                                        "Invalid refund response from payment provider");
                }

                long expectedAmountPaise;

                try {
                        expectedAmountPaise = refund.getAmount()
                                        .movePointRight(2)
                                        .longValueExact();

                } catch (ArithmeticException ex) {

                        throw new PaymentProviderException(
                                        "Refund amount has invalid precision");
                }

                if (gatewayRefund.amountPaise() != expectedAmountPaise
                                || gatewayRefund.currency() == null
                                || !refund.getCurrency().equalsIgnoreCase(
                                                gatewayRefund.currency())) {

                        throw new PaymentProviderException(
                                        "Refund response amount or currency does not match");
                }
        }

        private PaymentRefundStatus mapStatus(String providerStatus) {

                if (providerStatus == null) {
                        throw new PaymentProviderException(
                                        "Payment provider returned an empty refund status");
                }

                return switch (providerStatus.toLowerCase(Locale.ROOT)) {

                        case "processed" -> PaymentRefundStatus.PROCESSED;

                        case "pending" -> PaymentRefundStatus.PENDING;

                        case "failed" -> PaymentRefundStatus.FAILED;

                        default -> throw new PaymentProviderException(
                                        "Unsupported refund status from provider: "
                                                        + providerStatus);
                };
        }

        private PaymentRefundResponse toResponse(
                        PaymentRefund refund,
                        Payment payment) {

                return new PaymentRefundResponse(
                                refund.getId(),
                                refund.getPaymentId(),
                                refund.getProviderRefundId(),
                                refund.getAmount(),
                                refund.getCurrency(),
                                refund.getStatus(),
                                payment.getStatus(),
                                refund.getCreatedAt(),
                                refund.getUpdatedAt());
        }
}
