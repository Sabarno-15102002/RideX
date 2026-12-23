package com.ridex.payment.service.Impl;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.config.SecurityUtils;
import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentMethod;
import com.ridex.payment.dto.PaymentRefundStatus;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.dto.response.FareQuoteResponse;
import com.ridex.payment.dto.response.PaymentInitiationResponse;
import com.ridex.payment.dto.response.PaymentRefundResponse;
import com.ridex.payment.dto.response.PaymentResult;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.entity.PaymentRefund;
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
import com.ridex.payment.service.RefundFinalizationService;
import com.ridex.payment.service.RefundPreparationContext;
import com.ridex.payment.service.RefundPreparationService;
import com.ridex.payment.service.RiderIdentityService;
import com.ridex.payment.service.provider.PaymentProviderFactory;
import com.ridex.payment.service.util.OutboxEventService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

        @Mock
        PaymentRepository paymentRepository;

        @Mock
        RiderIdentityService riderIdentityService;

        @Mock
        PaymentProvider paymentProvider;

        @Mock
        PaymentProviderFactory paymentProviderFactory;

        @Mock
        PaymentAttemptRepository paymentAttemptRepository;

        @Mock
        OutboxEventService outboxEventService;

        @Mock
        PaymentMetrics paymentMetrics;

        @Mock
        PaymentGatewayFactory paymentGatewayFactory;

        @Mock
        PaymentGateway paymentGateway;

        @Mock
        PaymentProperties paymentProperties;

        @Mock
        PaymentAttemptPreparationService attemptPreparationService;

        @Mock
        PaymentAttemptFinalizationService attemptFinalizationService;

        @Mock
        RefundPreparationService refundPreparationService;

        @Mock
        RefundFinalizationService refundFinalizationService;

        @InjectMocks
        PaymentServiceImpl service;

        UUID paymentId;
        UUID tripId;
        UUID riderId;
        UUID userId;
        Payment payment;

        @BeforeEach
        void setUp() {
                paymentId = UUID.randomUUID();
                tripId = UUID.randomUUID();
                riderId = UUID.randomUUID();
                userId = UUID.randomUUID();

                payment = payment(PaymentStatus.PENDING);
        }

        @AfterEach
        void clearSecurityContext() {
                SecurityContextHolder.clearContext();
        }

        private Payment payment(PaymentStatus status) {
                Payment p = new Payment();
                p.setId(paymentId);
                p.setTripId(tripId);
                p.setRiderId(riderId);
                p.setAmount(new BigDecimal("125.50"));
                p.setCurrency("INR");
                p.setStatus(status);
                p.setIdempotencyKey("trip:" + tripId);
                p.setCreatedAt(Instant.now().minusSeconds(60));
                p.setUpdatedAt(Instant.now().minusSeconds(60));
                return p;
        }

        private TripCompletedEvent tripEvent() {
                return new TripCompletedEvent(
                                UUID.randomUUID(), tripId, riderId, UUID.randomUUID(),
                                12.9, 77.5, 13.0, 77.6,
                                Instant.now().minusSeconds(600), Instant.now());
        }

        private FareQuoteResponse fareQuote() {
                return new FareQuoteResponse(
                                tripId, riderId,
                                new BigDecimal("30.00"),
                                new BigDecimal("5.00"),
                                new BigDecimal("10.00"),
                                new BigDecimal("50.00"),
                                new BigDecimal("45.50"),
                                new BigDecimal("125.50"),
                                "INR");
        }

        @Test
        void createPendingPaymentCreatesPaymentAndOutboxEvent() {
                when(paymentRepository.findByTripId(tripId)).thenReturn(Optional.empty());
                when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
                        Payment saved = inv.getArgument(0);
                        saved.setId(paymentId);
                        return saved;
                });

                var response = service.createPendingPayment(tripEvent(), fareQuote());

                assertEquals(paymentId, response.id());
                assertEquals(tripId, response.tripId());
                assertEquals(riderId, response.riderId());
                assertEquals(new BigDecimal("125.50"), response.amount());
                assertEquals("INR", response.currency());
                assertEquals(PaymentStatus.PENDING, response.status());

                verify(paymentRepository).save(argThat(p -> p.getStatus() == PaymentStatus.PENDING
                                && p.getPaymentMethod() == null
                                && p.getIdempotencyKey().equals("trip:" + tripId)));
                verify(outboxEventService).savePaymentCreatedEvent(any());
        }

        @Test
        void createPendingPaymentReturnsExistingPaymentWithoutCreatingAnother() {
                Payment existing = payment(PaymentStatus.PENDING);
                when(paymentRepository.findByTripId(tripId)).thenReturn(Optional.of(existing));

                var response = service.createPendingPayment(tripEvent(), fareQuote());

                assertEquals(paymentId, response.id());
                verify(paymentRepository, never()).save(any());
                verifyNoInteractions(outboxEventService);
        }

        @Test
        void processPaymentSuccessUpdatesPaymentAndPublishesEvent() {
                when(paymentRepository.findById(paymentId))
                                .thenReturn(Optional.of(payment));

                when(paymentProviderFactory.getProvider())
                                .thenReturn(paymentProvider);

                when(paymentProvider.createPayment(payment))
                                .thenReturn(new PaymentResult(true, "provider-123", null));

                when(paymentRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                var response = service.processPayment(paymentId);

                assertEquals(PaymentStatus.SUCCESS, response.status());
                assertEquals("provider-123", response.providerPaymentId());

                verify(paymentProviderFactory).getProvider();
                verify(paymentProvider).createPayment(payment);
                verify(outboxEventService).savePaymentSucceededEvent(any());
                verify(paymentMetrics).recordPaymentSucceeded();
                verify(paymentRepository).save(payment);
        }

        @Test
        void processPaymentFailureUpdatesPaymentAndPublishesEvent() {
                when(paymentRepository.findById(paymentId))
                                .thenReturn(Optional.of(payment));

                when(paymentProviderFactory.getProvider())
                                .thenReturn(paymentProvider);

                when(paymentProvider.createPayment(payment))
                                .thenReturn(new PaymentResult(false, null, "declined"));

                when(paymentRepository.save(any()))
                                .thenAnswer(inv -> inv.getArgument(0));

                var response = service.processPayment(paymentId);

                assertEquals(PaymentStatus.FAILED, response.status());

                verify(paymentProviderFactory).getProvider();
                verify(paymentProvider).createPayment(payment);
                verify(outboxEventService).savePaymentFailedEvent(any());
                verify(paymentMetrics).recordPaymentFailed();
        }

        @Test
        void processPaymentRejectsNonPendingPayment() {
                payment.setStatus(PaymentStatus.SUCCESS);
                when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));

                assertThrows(InvalidPaymentStateException.class,
                                () -> service.processPayment(paymentId));

                verify(paymentProviderFactory, never()).getProvider();
                verify(paymentProvider, never()).createPayment(any());
                verify(paymentRepository, never()).save(any());
        }

        @Test
        void processPaymentRejectsUnknownPayment() {
                when(paymentRepository.findById(paymentId)).thenReturn(Optional.empty());

                assertThrows(ResourceNotFoundException.class,
                                () -> service.processPayment(paymentId));
        }

        @Test
        void refundSuccessfulPaymentCreatesGatewayRefundAndFinalizesIt() {

                payment.setStatus(PaymentStatus.SUCCESS);
                payment.setProviderPaymentId("pay_test123");

                UUID refundId = UUID.randomUUID();

                PaymentRefund refund = new PaymentRefund();
                refund.setId(refundId);
                refund.setPaymentId(paymentId);
                refund.setProviderPaymentId("pay_test123");
                refund.setAmount(new BigDecimal("125.50"));
                refund.setCurrency("INR");
                refund.setStatus(PaymentRefundStatus.REQUESTED);
                refund.setReceipt("rx-test-123");
                refund.setCreatedAt(Instant.now());
                refund.setUpdatedAt(Instant.now());

                RefundPreparationContext context = new RefundPreparationContext(payment, refund, true);

                when(refundPreparationService.prepare(paymentId))
                                .thenReturn(context);

                when(paymentGatewayFactory.getGateway())
                                .thenReturn(paymentGateway);

                GatewayRefund gatewayRefund = new GatewayRefund(
                                "rfnd_test123",
                                "pay_test123",
                                12550L,
                                "INR",
                                "processed");

                when(paymentGateway.createRefund(payment, refund))
                                .thenReturn(gatewayRefund);

                PaymentRefundResponse expected = new PaymentRefundResponse(
                                refundId,
                                paymentId,
                                "rfnd_test123",
                                new BigDecimal("125.50"),
                                "INR",
                                PaymentRefundStatus.PROCESSED,
                                PaymentStatus.REFUNDED,
                                refund.getCreatedAt(),
                                Instant.now());

                when(refundFinalizationService.finalizeRefund(refundId, gatewayRefund))
                                .thenReturn(expected);

                var response = service.refund(paymentId);

                assertEquals(PaymentRefundStatus.PROCESSED, response.status());
                assertEquals(PaymentStatus.REFUNDED, response.paymentStatus());
                assertEquals("rfnd_test123", response.providerRefundId());

                verify(refundPreparationService).prepare(paymentId);
                verify(paymentGatewayFactory).getGateway();
                verify(paymentGateway).createRefund(payment, refund);
                verify(refundFinalizationService)
                                .finalizeRefund(refundId, gatewayRefund);
        }

        @Test
        void refundExistingRequestDoesNotCallProviderAgain() {

                payment.setStatus(PaymentStatus.REFUND_PENDING);
                payment.setProviderPaymentId("pay_test123");

                PaymentRefund refund = new PaymentRefund();
                refund.setId(UUID.randomUUID());
                refund.setPaymentId(paymentId);
                refund.setProviderPaymentId("pay_test123");
                refund.setAmount(new BigDecimal("125.50"));
                refund.setCurrency("INR");
                refund.setStatus(PaymentRefundStatus.REQUESTED);
                refund.setReceipt("rx-existing");
                refund.setCreatedAt(Instant.now());
                refund.setUpdatedAt(Instant.now());

                when(refundPreparationService.prepare(paymentId))
                                .thenReturn(new RefundPreparationContext(
                                                payment, refund, false));

                var response = service.refund(paymentId);

                assertEquals(PaymentRefundStatus.REQUESTED, response.status());
                assertEquals(PaymentStatus.REFUND_PENDING, response.paymentStatus());

                verifyNoInteractions(paymentGatewayFactory);
                verifyNoInteractions(paymentGateway);
                verifyNoInteractions(refundFinalizationService);
        }

        @Test
        void refundProviderExceptionDoesNotFinalizeRefund() {

                payment.setStatus(PaymentStatus.SUCCESS);
                payment.setProviderPaymentId("pay_test123");

                PaymentRefund refund = new PaymentRefund();
                refund.setId(UUID.randomUUID());
                refund.setPaymentId(paymentId);
                refund.setProviderPaymentId("pay_test123");
                refund.setAmount(new BigDecimal("125.50"));
                refund.setCurrency("INR");
                refund.setStatus(PaymentRefundStatus.REQUESTED);
                refund.setReceipt("rx-timeout");
                refund.setCreatedAt(Instant.now());
                refund.setUpdatedAt(Instant.now());

                when(refundPreparationService.prepare(paymentId))
                                .thenReturn(new RefundPreparationContext(
                                                payment, refund, true));

                when(paymentGatewayFactory.getGateway())
                                .thenReturn(paymentGateway);

                when(paymentGateway.createRefund(payment, refund))
                                .thenThrow(new PaymentProviderException(
                                                "Unable to create refund"));

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.refund(paymentId));

                verify(refundPreparationService).prepare(paymentId);
                verify(paymentGateway).createRefund(payment, refund);
                verify(refundFinalizationService, never())
                                .finalizeRefund(any(), any());
        }

        @Test
        void refundRejectsInvalidPaymentState() {

                when(refundPreparationService.prepare(paymentId))
                                .thenThrow(new InvalidPaymentStateException(
                                                "Only successful payments can be refunded"));

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.refund(paymentId));

                verifyNoInteractions(paymentGatewayFactory);
                verifyNoInteractions(paymentGateway);
        }

        @Test
        void getPaymentForAuthenticatedRiderReturnsRiderPayment() {
                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
                        security.when(SecurityUtils::getCurrentUserId).thenReturn(userId);
                        when(riderIdentityService.getRiderIdByUserId(userId)).thenReturn(riderId);
                        when(paymentRepository.findByRiderIdAndTripId(riderId, tripId))
                                        .thenReturn(Optional.of(payment));

                        var response = service.getPaymentForAuthenticatedRider(tripId);

                        assertEquals(paymentId, response.id());
                        verify(paymentRepository).findByRiderIdAndTripId(riderId, tripId);
                }
        }

        @Test
        void getPaymentForAuthenticatedRiderThrowsWhenPaymentNotFound() {
                try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
                        security.when(SecurityUtils::getCurrentUserId).thenReturn(userId);
                        when(riderIdentityService.getRiderIdByUserId(userId)).thenReturn(riderId);
                        when(paymentRepository.findByRiderIdAndTripId(riderId, tripId))
                                        .thenReturn(Optional.empty());

                        assertThrows(ResourceNotFoundException.class,
                                        () -> service.getPaymentForAuthenticatedRider(tripId));
                }
        }

        @Test
        void initiatePaymentCreatesFirstAttemptAndStoresProviderReference() {

                // Arrange
                UUID attemptId = UUID.randomUUID();

                PaymentAttempt attempt = new PaymentAttempt();
                attempt.setId(attemptId);
                attempt.setPaymentId(paymentId);
                attempt.setAttemptNumber(1);
                attempt.setIdempotencyKey(
                                "payment:" + paymentId + ":attempt:1");
                attempt.setAmount(payment.getAmount());
                attempt.setCurrency(payment.getCurrency());
                attempt.setPaymentMethod(PaymentMethod.CARD);
                attempt.setStatus(PaymentAttemptStatus.PROCESSING);
                attempt.setCreatedAt(Instant.now());
                attempt.setUpdatedAt(Instant.now());

                PaymentAttemptContext context = new PaymentAttemptContext(payment, attempt);

                GatewayOrder gatewayOrder = new GatewayOrder(
                                "provider-abc",
                                12550L,
                                "INR",
                                "created");

                when(attemptPreparationService.prepare(
                                paymentId,
                                PaymentMethod.CARD))
                                .thenReturn(context);

                when(paymentGatewayFactory.getGateway())
                                .thenReturn(paymentGateway);

                when(paymentGateway.createOrder(payment, attempt))
                                .thenReturn(gatewayOrder);

                when(attemptFinalizationService.attachProviderOrder(
                                attemptId,
                                "provider-abc"))
                                .thenAnswer(invocation -> {
                                        attempt.setProviderOrderId("provider-abc");
                                        return attempt;
                                });

                when(paymentProperties.getProvider())
                                .thenReturn("mock");

                // Act
                PaymentInitiationResponse response = service.initiatePayment(paymentId, PaymentMethod.CARD);

                // Assert response
                assertNotNull(response);

                assertEquals(paymentId, response.paymentId());
                assertEquals(attemptId, response.attemptId());
                assertEquals("mock", response.provider());
                assertEquals("provider-abc", response.providerOrderId());
                assertEquals(12550L, response.amountPaise());
                assertEquals("INR", response.currency());
                assertEquals(PaymentAttemptStatus.PROCESSING, response.status());

                // Verify preparation
                verify(attemptPreparationService)
                                .prepare(paymentId, PaymentMethod.CARD);

                // Verify gateway order creation
                verify(paymentGatewayFactory).getGateway();

                verify(paymentGateway)
                                .createOrder(payment, attempt);

                // Verify provider order ID is attached to the attempt
                verify(attemptFinalizationService)
                                .attachProviderOrder(attemptId, "provider-abc");

                // Ensure the old payment provider flow is not used
                verifyNoInteractions(paymentProvider);
        }

        @Test
        void initiatePaymentRejectsPaymentOwnedByAnotherRider() {

                when(attemptPreparationService.prepare(paymentId, PaymentMethod.CARD))
                                .thenThrow(new ResourceNotFoundException("Payment not found"));

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> service.initiatePayment(paymentId, PaymentMethod.CARD));

                verifyNoInteractions(paymentGatewayFactory);
        }

        @Test
        void initiatePaymentRejectsNonPendingPayment() {

                when(attemptPreparationService.prepare(paymentId, PaymentMethod.CARD))
                                .thenThrow(new InvalidPaymentStateException(
                                                "Payment cannot be initiated"));

                assertThrows(
                                InvalidPaymentStateException.class,
                                () -> service.initiatePayment(paymentId, PaymentMethod.CARD));

                verifyNoInteractions(paymentGatewayFactory);
        }

        @Test
        void initiatePaymentThrowsWhenProviderDeclines() {

                UUID attemptId = UUID.randomUUID();

                PaymentAttempt attempt = new PaymentAttempt();
                attempt.setId(attemptId);
                attempt.setPaymentId(paymentId);
                attempt.setAttemptNumber(1);
                attempt.setIdempotencyKey("payment:" + paymentId + ":attempt:1");
                attempt.setAmount(payment.getAmount());
                attempt.setCurrency(payment.getCurrency());
                attempt.setPaymentMethod(PaymentMethod.CARD);
                attempt.setStatus(PaymentAttemptStatus.PROCESSING);
                attempt.setCreatedAt(Instant.now());
                attempt.setUpdatedAt(Instant.now());

                when(attemptPreparationService.prepare(paymentId, PaymentMethod.CARD))
                                .thenReturn(new PaymentAttemptContext(payment, attempt));

                when(paymentProperties.getProvider()).thenReturn("mock");

                when(paymentGatewayFactory.getGateway()).thenReturn(paymentGateway);

                when(paymentGateway.createOrder(payment, attempt))
                                .thenThrow(new PaymentProviderException("Provider declined"));

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.initiatePayment(paymentId, PaymentMethod.CARD));

                verify(attemptPreparationService)
                                .prepare(paymentId, PaymentMethod.CARD);

                verify(paymentGateway).createOrder(payment, attempt);

                verify(attemptFinalizationService, never())
                                .attachProviderOrder(any(UUID.class), anyString());

                verifyNoInteractions(paymentProvider);
        }

        @Test
        void initiatePaymentThrowsWhenPaymentDoesNotExist() {

                when(attemptPreparationService.prepare(paymentId, PaymentMethod.CARD))
                                .thenThrow(new ResourceNotFoundException("Payment not found"));

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> service.initiatePayment(paymentId, PaymentMethod.CARD));

                verifyNoInteractions(paymentGatewayFactory);
        }
}
