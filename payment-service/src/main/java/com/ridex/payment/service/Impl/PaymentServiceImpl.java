package com.ridex.payment.service.Impl;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.config.SecurityUtils;
import com.ridex.payment.dto.PaymentMethod;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.dto.response.FareQuoteResponse;
import com.ridex.payment.dto.response.PaymentInitiationResponse;
import com.ridex.payment.dto.response.PaymentRefundResponse;
import com.ridex.payment.dto.response.PaymentResponse;
import com.ridex.payment.dto.response.PaymentResult;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.entity.PaymentRefund;
import com.ridex.payment.event.PaymentCreatedEvent;
import com.ridex.payment.event.PaymentFailedEvent;
import com.ridex.payment.event.PaymentRefundedEvent;
import com.ridex.payment.event.PaymentSucceededEvent;
import com.ridex.payment.event.TripCompletedEvent;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.exception.PaymentProviderException;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.gateway.GatewayOrder;
import com.ridex.payment.gateway.GatewayRefund;
import com.ridex.payment.gateway.PaymentGateway;
import com.ridex.payment.gateway.PaymentGatewayFactory;
import com.ridex.payment.repository.PaymentAttemptRepository;
import com.ridex.payment.repository.PaymentRepository;
import com.ridex.payment.service.PaymentAttemptContext;
import com.ridex.payment.service.PaymentAttemptFinalizationService;
import com.ridex.payment.service.PaymentAttemptPreparationService;
import com.ridex.payment.service.PaymentProvider;
import com.ridex.payment.service.PaymentService;
import com.ridex.payment.service.RefundFinalizationService;
import com.ridex.payment.service.RefundPreparationContext;
import com.ridex.payment.service.RefundPreparationService;
import com.ridex.payment.service.RiderIdentityService;
import com.ridex.payment.service.provider.PaymentProviderFactory;
import com.ridex.payment.service.util.OutboxEventService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

        private final PaymentRepository paymentRepository;
        private final RiderIdentityService riderIdentityService;
        private final PaymentProviderFactory paymentProviderFactory;
        private final PaymentAttemptRepository paymentAttemptRepository;
        private final OutboxEventService outboxEventService;
        private final PaymentMetrics paymentMetrics;
        private final PaymentGatewayFactory paymentGatewayFactory;
        private final PaymentProperties paymentProperties;
        private final PaymentAttemptPreparationService attemptPreparationService;
        private final PaymentAttemptFinalizationService attemptFinalizationService;
        private final RefundPreparationService refundPreparationService;
        private final RefundFinalizationService refundFinalizationService;

        @Override
        @Transactional
        public PaymentResponse createPendingPayment(TripCompletedEvent event, FareQuoteResponse fareQuote) {

                Optional<Payment> existing = paymentRepository.findByTripId(event.tripId());

                if (existing.isPresent()) {
                        return toResponse(existing.get());
                }

                Payment payment = new Payment();

                payment.setTripId(event.tripId());
                payment.setRiderId(event.riderId());

                payment.setAmount(fareQuote.totalFare());
                payment.setCurrency(fareQuote.currency());

                payment.setStatus(PaymentStatus.PENDING);
                payment.setPaymentMethod(null);
                payment.setIdempotencyKey("trip:" + event.tripId());

                Instant now = Instant.now();

                payment.setCreatedAt(now);
                payment.setUpdatedAt(now);

                Payment createdPayment = paymentRepository.save(payment);

                PaymentCreatedEvent paymentCreatedEvent = new PaymentCreatedEvent(
                                UUID.randomUUID(),
                                createdPayment.getId(),
                                createdPayment.getTripId(),
                                createdPayment.getRiderId(),
                                createdPayment.getAmount(),
                                createdPayment.getCurrency(),
                                Instant.now());
                outboxEventService.savePaymentCreatedEvent(paymentCreatedEvent);
                return toResponse(createdPayment);
        }

        @Override
        public PaymentRefundResponse refund(UUID paymentId) {

                // Transaction 1: persist refund request and mark payment REFUND_PENDING.
                RefundPreparationContext context = refundPreparationService.prepare(paymentId);

                // An existing request is returned without making another provider call.
                // This prevents accidental duplicate refunds after an uncertain timeout.
                if (!context.createdNow()) {
                        return toRefundResponse(context.refund(), context.payment());
                }

                PaymentGateway gateway = paymentGatewayFactory.getGateway();

                // External provider call: deliberately outside a database transaction.
                // If this throws, the refund remains REQUESTED for later reconciliation.
                GatewayRefund gatewayRefund = gateway.createRefund(
                                context.payment(),
                                context.refund());

                // Transaction 2: persist provider refund ID and returned status.
                return refundFinalizationService.finalizeRefund(
                                context.refund().getId(),
                                gatewayRefund);
        }

        private PaymentRefundResponse toRefundResponse(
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

        @Override
        @Transactional
        public PaymentResponse processPayment(UUID paymentId) {

                Payment payment = getPayment(paymentId);

                if (payment.getStatus() != PaymentStatus.PENDING) {
                        throw new InvalidPaymentStateException(
                                        "Payment cannot be processed from status "
                                                        + payment.getStatus());
                }

                PaymentProvider provider = paymentProviderFactory.getProvider();

                PaymentResult result = provider.createPayment(payment);

                if (result.successful()) {
                        payment.setStatus(PaymentStatus.SUCCESS);
                        payment.setProviderPaymentId(result.providerPaymentId());

                        PaymentSucceededEvent event = new PaymentSucceededEvent(
                                        UUID.randomUUID(),
                                        paymentId,
                                        payment.getTripId(),
                                        payment.getRiderId(),
                                        payment.getAmount(),
                                        payment.getCurrency(),
                                        Instant.now());
                        paymentMetrics.recordPaymentSucceeded();
                        paymentMetrics.recordPaymentProcessingDuration(
                                        Instant.now().toEpochMilli() - payment.getCreatedAt().toEpochMilli());
                        outboxEventService.savePaymentSucceededEvent(event);
                } else {
                        payment.setStatus(PaymentStatus.FAILED);

                        PaymentFailedEvent event = new PaymentFailedEvent(
                                        UUID.randomUUID(),
                                        paymentId,
                                        payment.getTripId(),
                                        payment.getRiderId(),
                                        payment.getAmount(),
                                        payment.getCurrency(),
                                        Instant.now());
                        paymentMetrics.recordPaymentFailed();
                        paymentMetrics.recordPaymentProcessingDuration(
                                        Instant.now().toEpochMilli() - payment.getCreatedAt().toEpochMilli());
                        outboxEventService.savePaymentFailedEvent(event);
                }

                payment.setUpdatedAt(Instant.now());

                return toResponse(paymentRepository.save(payment));
        }

        private Payment getPayment(UUID paymentId) {
                return paymentRepository.findById(paymentId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment details not found with id:" + paymentId));
        }

        private PaymentResponse toResponse(Payment payment) {
                return new PaymentResponse(
                                payment.getId(),
                                payment.getTripId(),
                                payment.getRiderId(),
                                payment.getAmount(),
                                payment.getCurrency(),
                                payment.getStatus(),
                                payment.getPaymentMethod(),
                                payment.getProviderPaymentId(),
                                payment.getCreatedAt(),
                                payment.getUpdatedAt());
        }

        @Override
        public PaymentResponse getPaymentForAuthenticatedRider(UUID tripId) {
                UUID userId = SecurityUtils.getCurrentUserId();
                UUID riderId = riderIdentityService.getRiderIdByUserId(userId);

                Payment payment = paymentRepository
                                .findByRiderIdAndTripId(riderId, tripId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment not found for trip: " + tripId));

                return toResponse(payment);
        }

        @Override
        public PaymentInitiationResponse initiatePayment(
                        UUID paymentId,
                        PaymentMethod paymentMethod) {

                // Transaction 1: persist the attempt before contacting the provider.
                PaymentAttemptContext context = attemptPreparationService.prepare(
                                paymentId,
                                paymentMethod);

                PaymentAttempt attempt = context.attempt();

                String provider = paymentProperties.getProvider()
                                .trim()
                                .toLowerCase();

                String keyId = null;
                String providerOrderId = attempt.getProviderOrderId();
                long amountPaise = attempt.getAmount()
                                .movePointRight(2)
                                .longValueExact();

                // An existing order is reused; never create another order for it.
                if (providerOrderId == null) {
                        PaymentGateway gateway = paymentGatewayFactory.getGateway();

                        // No database transaction is held during this network call.
                        GatewayOrder order = gateway.createOrder(
                                        context.payment(),
                                        attempt);

                        // Transaction 2: attach the provider's order ID.
                        PaymentAttempt finalized = attemptFinalizationService.attachProviderOrder(
                                        attempt.getId(),
                                        order.orderId());

                        providerOrderId = finalized.getProviderOrderId();
                        amountPaise = order.amountPaise();
                }

                if ("razorpay".equals(provider)) {
                        keyId = paymentProperties.getRazorpay().getKeyId();
                }

                return new PaymentInitiationResponse(
                                paymentId,
                                attempt.getId(),
                                provider,
                                providerOrderId,
                                keyId,
                                amountPaise,
                                attempt.getCurrency(),
                                attempt.getStatus());
        }
}
