package com.ridex.payment.gateway;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentMethod;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.exception.InvalidPaymentSignatureException;
import com.ridex.payment.exception.PaymentProviderException;

class MockPaymentGatewayTest {

    private MockPaymentGateway gateway;
    private Payment payment;
    private PaymentAttempt attempt;

    @BeforeEach
    void setUp() {
        gateway = new MockPaymentGateway();

        UUID paymentId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();

        payment = new Payment();
        payment.setId(paymentId);
        payment.setTripId(UUID.randomUUID());
        payment.setAmount(new BigDecimal("125.50"));
        payment.setCurrency("INR");
        payment.setStatus(PaymentStatus.PENDING);

        attempt = new PaymentAttempt(
                attemptId,
                paymentId,
                1,
                "test-idempotency-key",
                PaymentAttemptStatus.PROCESSING,
                Instant.now(),
                Instant.now());

        attempt.setAmount(new BigDecimal("125.50"));
        attempt.setCurrency("INR");
        attempt.setPaymentMethod(PaymentMethod.CARD);
        attempt.setProviderOrderId("mock_order_" + attemptId);
    }

    @Test
    void createsOrderWithoutCompletingPayment() {
        GatewayOrder order = gateway.createOrder(payment, attempt);

        assertNotNull(order);
        assertEquals("mock_order_" + attempt.getId(), order.orderId());
        assertEquals(12550L, order.amountPaise());
        assertEquals("INR", order.currency());
        assertEquals("created", order.status());

        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        assertEquals(PaymentAttemptStatus.PROCESSING, attempt.getStatus());
        assertNull(payment.getProviderPaymentId());
    }

    @Test
    void verifiesValidMockCheckout() {
        GatewayPayment result = gateway.verifyPayment(
                payment,
                attempt,
                "mock_payment_" + attempt.getId(),
                "mock-valid-checkout-signature");

        assertNotNull(result);
        assertEquals("mock_payment_" + attempt.getId(), result.paymentId());
        assertEquals(attempt.getProviderOrderId(), result.orderId());
        assertEquals(12550L, result.amountPaise());
        assertEquals("INR", result.currency());
        assertEquals("captured", result.status());

        // Verification does not itself mark our database payment successful.
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        assertEquals(PaymentAttemptStatus.PROCESSING, attempt.getStatus());
    }

    @Test
    void rejectsInvalidMockSignature() {
        assertThrows(
                InvalidPaymentSignatureException.class,
                () -> gateway.verifyPayment(
                        payment,
                        attempt,
                        "mock_payment_" + attempt.getId(),
                        "invalid-signature"));
    }

    @Test
    void rejectsUnexpectedMockPaymentId() {
        assertThrows(
                PaymentProviderException.class,
                () -> gateway.verifyPayment(
                        payment,
                        attempt,
                        "mock_payment_someone_else",
                        "mock-valid-checkout-signature"));
    }
}
