package com.ridex.payment.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.payment.dto.PaymentRefundStatus;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentRefund;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.repository.PaymentRefundRepository;
import com.ridex.payment.repository.PaymentRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RefundPreparationService {

        private final PaymentRepository paymentRepository;
        private final PaymentRefundRepository refundRepository;

        @Transactional
        public RefundPreparationContext prepare(UUID paymentId) {

                Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Payment details not found with id: " + paymentId));

                var existingRefund = refundRepository.findByPaymentId(paymentId);

                if (existingRefund.isPresent()) {
                        return new RefundPreparationContext(
                                        payment,
                                        existingRefund.get(),
                                        false);
                }

                if (payment.getStatus() != PaymentStatus.SUCCESS) {
                        throw new InvalidPaymentStateException(
                                        "Only successful payments can be refunded");
                }

                if (payment.getProviderPaymentId() == null
                                || payment.getProviderPaymentId().isBlank()) {
                        throw new InvalidPaymentStateException(
                                        "Payment does not have a provider payment ID");
                }

                Instant now = Instant.now();

                PaymentRefund refund = new PaymentRefund();

                refund.setId(UUID.randomUUID());
                refund.setPaymentId(payment.getId());
                refund.setProviderPaymentId(payment.getProviderPaymentId());

                // Razorpay receipt limit is 40 characters.
                refund.setReceipt(
                                "rx" + UUID.randomUUID().toString().replace("-", ""));

                // Stage 2 supports full refunds only.
                refund.setAmount(payment.getAmount());
                refund.setCurrency(payment.getCurrency());

                refund.setStatus(PaymentRefundStatus.REQUESTED);
                refund.setCreatedAt(now);
                refund.setUpdatedAt(now);

                payment.setStatus(PaymentStatus.REFUND_PENDING);
                payment.setUpdatedAt(now);

                paymentRepository.save(payment);
                refundRepository.save(refund);

                return new RefundPreparationContext(
                                payment,
                                refund,
                                true);
        }
}