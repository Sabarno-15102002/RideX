package com.ridex.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentMethod;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.dto.response.PaymentVerificationResponse;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.exception.InvalidPaymentStateException;
import com.ridex.payment.exception.InvalidPaymentSignatureException;
import com.ridex.payment.gateway.GatewayPayment;
import com.ridex.payment.gateway.PaymentGateway;
import com.ridex.payment.gateway.PaymentGatewayFactory;

@ExtendWith(MockitoExtension.class)
class PaymentCheckoutVerificationServiceTest {

    @Mock
    PaymentAttemptPreparationService preparationService;

    @Mock
    PaymentAttemptFinalizationService finalizationService;

    @Mock
    PaymentGatewayFactory gatewayFactory;

    @Mock
    PaymentGateway gateway;

    @InjectMocks
    PaymentCheckoutVerificationService service;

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
        attempt.setPaymentMethod(PaymentMethod.CARD);
        attempt.setProviderOrderId("order_test123");
    }

    @Test
    void verifiesCheckoutAndAttachesProviderPaymentId() {
        when(preparationService.prepareForVerification(
                paymentId,
                attemptId,
                "order_test123"))
                .thenReturn(new PaymentAttemptContext(payment, attempt));

        when(gatewayFactory.getGateway()).thenReturn(gateway);

        when(gateway.verifyPayment(
                payment,
                attempt,
                "pay_test123",
                "valid-signature"))
                .thenReturn(new GatewayPayment(
                        "pay_test123",
                        "order_test123",
                        12550L,
                        "INR",
                        "captured"));

        when(finalizationService.attachProviderPayment(
                paymentId,
                attemptId,
                "pay_test123"))
                .thenReturn(attempt);

        PaymentVerificationResponse response = service.verify(
                paymentId,
                attemptId,
                "order_test123",
                "pay_test123",
                "valid-signature");

        assertEquals(paymentId, response.paymentId());
        assertEquals(attemptId, response.attemptId());
        assertEquals("pay_test123", response.providerPaymentId());
        assertEquals("captured", response.providerStatus());
        assertEquals(PaymentAttemptStatus.PROCESSING, response.status());

        verify(preparationService).prepareForVerification(
                paymentId,
                attemptId,
                "order_test123");

        verify(gateway).verifyPayment(
                payment,
                attempt,
                "pay_test123",
                "valid-signature");

        verify(finalizationService).attachProviderPayment(
                paymentId,
                attemptId,
                "pay_test123");
    }

    @Test
    void doesNotAttachPaymentWhenGatewayRejectsSignature() {
        when(preparationService.prepareForVerification(
                paymentId,
                attemptId,
                "order_test123"))
                .thenReturn(new PaymentAttemptContext(payment, attempt));

        when(gatewayFactory.getGateway()).thenReturn(gateway);

        when(gateway.verifyPayment(
                payment,
                attempt,
                "pay_test123",
                "invalid-signature"))
                .thenThrow(new InvalidPaymentSignatureException(
                        "Invalid signature"));

        assertThrows(
                InvalidPaymentSignatureException.class,
                () -> service.verify(
                        paymentId,
                        attemptId,
                        "order_test123",
                        "pay_test123",
                        "invalid-signature"));

        verify(finalizationService, never()).attachProviderPayment(
                any(), any(), anyString());
    }

    @Test
    void doesNotAttachPaymentWhenGatewayRejectsProviderDetails() {
        when(preparationService.prepareForVerification(
                paymentId,
                attemptId,
                "order_test123"))
                .thenReturn(new PaymentAttemptContext(payment, attempt));

        when(gatewayFactory.getGateway()).thenReturn(gateway);

        when(gateway.verifyPayment(
                payment,
                attempt,
                "pay_test123",
                "valid-signature"))
                .thenThrow(new InvalidPaymentStateException(
                        "Payment details mismatch"));

        assertThrows(
                InvalidPaymentStateException.class,
                () -> service.verify(
                        paymentId,
                        attemptId,
                        "order_test123",
                        "pay_test123",
                        "valid-signature"));

        verify(finalizationService, never()).attachProviderPayment(
                any(), any(), anyString());
    }

    @Test
    void stopsWhenPreparationRejectsAttempt() {
        when(preparationService.prepareForVerification(
                paymentId,
                attemptId,
                "order_wrong"))
                .thenThrow(new InvalidPaymentStateException(
                        "Provider order mismatch"));

        assertThrows(
                InvalidPaymentStateException.class,
                () -> service.verify(
                        paymentId,
                        attemptId,
                        "order_wrong",
                        "pay_test123",
                        "valid-signature"));

        verifyNoInteractions(gatewayFactory);
        verifyNoInteractions(gateway);
        verifyNoInteractions(finalizationService);
    }
}
