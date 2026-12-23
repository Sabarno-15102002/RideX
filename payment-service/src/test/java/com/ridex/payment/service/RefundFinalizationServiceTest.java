package com.ridex.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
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

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentRefundStatus;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentRefund;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.exception.PaymentProviderException;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.gateway.GatewayRefund;
import com.ridex.payment.repository.PaymentRefundRepository;
import com.ridex.payment.repository.PaymentRepository;
import com.ridex.payment.service.util.OutboxEventService;

@ExtendWith(MockitoExtension.class)
class RefundFinalizationServiceTest {

        @Mock
        private PaymentRepository paymentRepository;

        @Mock
        private PaymentRefundRepository refundRepository;

        @Mock
        private OutboxEventService outboxEventService;

        @Mock
        private PaymentMetrics paymentMetrics;

        @InjectMocks
        private RefundFinalizationService service;

        private UUID paymentId;
        private UUID refundId;

        private Payment payment;
        private PaymentRefund refund;

        @BeforeEach
        void setUp() {

                paymentId = UUID.randomUUID();
                refundId = UUID.randomUUID();

                Instant now = Instant.now();

                payment = new Payment();
                payment.setId(paymentId);
                payment.setTripId(UUID.randomUUID());
                payment.setRiderId(UUID.randomUUID());
                payment.setAmount(new BigDecimal("125.50"));
                payment.setCurrency("INR");
                payment.setStatus(PaymentStatus.REFUND_PENDING);
                payment.setProviderPaymentId("pay_test123");
                payment.setCreatedAt(now);
                payment.setUpdatedAt(now);

                refund = new PaymentRefund();
                refund.setId(refundId);
                refund.setPaymentId(paymentId);
                refund.setProviderPaymentId("pay_test123");
                refund.setReceipt("refund_test123");
                refund.setAmount(new BigDecimal("125.50"));
                refund.setCurrency("INR");
                refund.setStatus(PaymentRefundStatus.REQUESTED);
                refund.setCreatedAt(now);
                refund.setUpdatedAt(now);
        }

        private GatewayRefund gatewayRefund(
                        String status,
                        String failureReason) {

                return new GatewayRefund(
                                "rfnd_test123",
                                "pay_test123",
                                12550L,
                                "INR",
                                status,
                                failureReason);
        }

        private void stubRefundLookup() {
                when(refundRepository.findByIdForUpdate(refundId))
                                .thenReturn(Optional.of(refund));

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.of(payment));
        }

        @Test
        void processesSuccessfulRefundAndCreatesOutboxEvent() {

                stubRefundLookup();

                service.finalizeRefund(
                                refundId,
                                gatewayRefund("processed", null));

                assertEquals(
                                PaymentRefundStatus.PROCESSED,
                                refund.getStatus());

                assertEquals(
                                PaymentStatus.REFUNDED,
                                payment.getStatus());

                assertEquals(
                                "rfnd_test123",
                                refund.getProviderRefundId());

                assertNull(refund.getFailureReason());

                verify(refundRepository).save(refund);
                verify(paymentRepository).save(payment);

                verify(outboxEventService, times(1))
                                .savePaymentRefundedEvent(any());

                verify(paymentMetrics).recordPaymentRefunded();
                verify(paymentMetrics).recordPaymentProcessingDuration(anyLong());
        }

        @Test
        void failedRefundRestoresPaymentToSuccess() {

                stubRefundLookup();

                service.finalizeRefund(
                                refundId,
                                gatewayRefund(
                                                "failed",
                                                "Insufficient balance"));

                assertEquals(
                                PaymentRefundStatus.FAILED,
                                refund.getStatus());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());

                assertEquals(
                                "Insufficient balance",
                                refund.getFailureReason());

                verify(refundRepository).save(refund);
                verify(paymentRepository).save(payment);

                verify(outboxEventService, never())
                                .savePaymentRefundedEvent(any());

                verify(paymentMetrics, never())
                                .recordPaymentRefunded();
        }

        @Test
        void failedRefundUsesDefaultFailureReasonWhenProviderReasonIsMissing() {

                stubRefundLookup();

                service.finalizeRefund(
                                refundId,
                                gatewayRefund("failed", null));

                assertEquals(
                                "Refund rejected by payment provider",
                                refund.getFailureReason());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());
        }

        @Test
        void pendingRefundKeepsPaymentInRefundPendingState() {

                stubRefundLookup();

                service.finalizeRefund(
                                refundId,
                                gatewayRefund("pending", null));

                assertEquals(
                                PaymentRefundStatus.PENDING,
                                refund.getStatus());

                assertEquals(
                                PaymentStatus.REFUND_PENDING,
                                payment.getStatus());

                verify(outboxEventService, never())
                                .savePaymentRefundedEvent(any());
        }

        @Test
        void failedRefundCanLaterBecomeProcessed() {

                refund.setStatus(PaymentRefundStatus.FAILED);
                refund.setProviderRefundId("rfnd_test123");
                refund.setFailureReason("Temporary provider failure");

                payment.setStatus(PaymentStatus.SUCCESS);

                stubRefundLookup();

                service.finalizeRefund(
                                refundId,
                                gatewayRefund("processed", null));

                assertEquals(
                                PaymentRefundStatus.PROCESSED,
                                refund.getStatus());

                assertEquals(
                                PaymentStatus.REFUNDED,
                                payment.getStatus());

                assertNull(refund.getFailureReason());

                verify(outboxEventService, times(1))
                                .savePaymentRefundedEvent(any());
        }

        @Test
        void processedRefundCannotBeRevertedToFailed() {

                refund.setStatus(PaymentRefundStatus.PROCESSED);
                refund.setProviderRefundId("rfnd_test123");

                payment.setStatus(PaymentStatus.REFUNDED);

                stubRefundLookup();

                service.finalizeRefund(
                                refundId,
                                gatewayRefund(
                                                "failed",
                                                "Delayed failure notification"));

                assertEquals(
                                PaymentRefundStatus.PROCESSED,
                                refund.getStatus());

                assertEquals(
                                PaymentStatus.REFUNDED,
                                payment.getStatus());

                verify(refundRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());

                verify(outboxEventService, never())
                                .savePaymentRefundedEvent(any());
        }

        @Test
        void failedRefundCannotBeRevertedToPending() {

                refund.setStatus(PaymentRefundStatus.FAILED);
                refund.setProviderRefundId("rfnd_test123");

                payment.setStatus(PaymentStatus.SUCCESS);

                stubRefundLookup();

                service.finalizeRefund(
                                refundId,
                                gatewayRefund("pending", null));

                assertEquals(
                                PaymentRefundStatus.FAILED,
                                refund.getStatus());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                payment.getStatus());

                verify(refundRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());
        }

        @Test
        void repeatedProcessedNotificationDoesNotCreateAnotherOutboxEvent() {

                refund.setStatus(PaymentRefundStatus.PROCESSED);
                refund.setProviderRefundId("rfnd_test123");

                payment.setStatus(PaymentStatus.REFUNDED);

                stubRefundLookup();

                service.finalizeRefund(
                                refundId,
                                gatewayRefund("processed", null));

                verify(outboxEventService, never())
                                .savePaymentRefundedEvent(any());

                verify(paymentMetrics, never())
                                .recordPaymentRefunded();
        }

        @Test
        void rejectsDifferentProviderRefundId() {

                refund.setProviderRefundId("rfnd_existing");

                stubRefundLookup();

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.finalizeRefund(
                                                refundId,
                                                gatewayRefund("processed", null)));

                verify(refundRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());

                verifyNoInteractions(outboxEventService);
        }

        @Test
        void rejectsIncorrectRefundAmount() {

                stubRefundLookup();

                GatewayRefund invalidRefund = new GatewayRefund(
                                "rfnd_test123",
                                "pay_test123",
                                10000L,
                                "INR",
                                "processed");

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.finalizeRefund(refundId, invalidRefund));

                verify(refundRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());

                verifyNoInteractions(outboxEventService);
        }

        @Test
        void rejectsIncorrectCurrency() {

                stubRefundLookup();

                GatewayRefund invalidRefund = new GatewayRefund(
                                "rfnd_test123",
                                "pay_test123",
                                12550L,
                                "USD",
                                "processed");

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.finalizeRefund(refundId, invalidRefund));

                verify(refundRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());

                verifyNoInteractions(outboxEventService);
        }

        @Test
        void rejectsIncorrectProviderPaymentId() {

                stubRefundLookup();

                GatewayRefund invalidRefund = new GatewayRefund(
                                "rfnd_test123",
                                "pay_another",
                                12550L,
                                "INR",
                                "processed");

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.finalizeRefund(refundId, invalidRefund));

                verify(refundRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());
        }

        @Test
        void rejectsUnsupportedProviderRefundStatus() {

                stubRefundLookup();

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.finalizeRefund(
                                                refundId,
                                                gatewayRefund("cancelled", null)));

                verify(refundRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());

                verifyNoInteractions(outboxEventService);
        }

        @Test
        void rejectsUnknownRefundId() {

                when(refundRepository.findByIdForUpdate(refundId))
                                .thenReturn(Optional.empty());

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> service.finalizeRefund(
                                                refundId,
                                                gatewayRefund("processed", null)));

                verifyNoInteractions(paymentRepository);
                verifyNoInteractions(outboxEventService);
        }

        @Test
        void rejectsMissingPaymentForRefund() {

                stubRefundLookup();

                when(paymentRepository.findByIdForUpdate(paymentId))
                                .thenReturn(Optional.empty());

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> service.finalizeRefund(
                                                refundId,
                                                gatewayRefund("processed", null)));

                verify(refundRepository, never()).save(any());
                verifyNoInteractions(outboxEventService);
        }

        @Test
        void rejectsInvalidRefundAmountPrecision() {

                refund.setAmount(new BigDecimal("125.501"));

                stubRefundLookup();

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.finalizeRefund(
                                                refundId,
                                                gatewayRefund("processed", null)));

                verify(refundRepository, never()).save(any());
                verify(paymentRepository, never()).save(any());

                verifyNoInteractions(outboxEventService);
        }
}
