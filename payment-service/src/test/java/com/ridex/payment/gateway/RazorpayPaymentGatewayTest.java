package com.ridex.payment.gateway;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.razorpay.PaymentClient;
import com.razorpay.RazorpayClient;
import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentMethod;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.exception.InvalidPaymentSignatureException;
import com.ridex.payment.exception.PaymentProviderException;

class RazorpayPaymentGatewayTest {

        private static final String KEY_SECRET = "test_key_secret";
        private static final String ORDER_ID = "order_test123";
        private static final String PAYMENT_ID = "pay_test123";

        private RazorpayClientFactory clientFactory;
        private PaymentProperties properties;
        private RazorpayPaymentGateway gateway;

        private RazorpayClient razorpayClient;
        private PaymentClient paymentClient;
        private com.razorpay.Payment razorpayPayment;

        private Payment payment;
        private PaymentAttempt attempt;

        @BeforeEach
        void setUp() {
                clientFactory = mock(RazorpayClientFactory.class);

                properties = new PaymentProperties();
                properties.getRazorpay().setKeyId("rzp_test_key");
                properties.getRazorpay().setKeySecret(KEY_SECRET);
                properties.getRazorpay().setCurrency("INR");

                gateway = new RazorpayPaymentGateway(clientFactory, properties);

                razorpayClient = mock(RazorpayClient.class);
                paymentClient = mock(PaymentClient.class);
                razorpayPayment = mock(com.razorpay.Payment.class);

                razorpayClient.payments = paymentClient;

                when(clientFactory.createClient()).thenReturn(razorpayClient);

                UUID paymentId = UUID.randomUUID();

                payment = new Payment();
                payment.setId(paymentId);
                payment.setTripId(UUID.randomUUID());
                payment.setAmount(new BigDecimal("125.50"));
                payment.setCurrency("INR");
                payment.setStatus(PaymentStatus.PENDING);

                attempt = new PaymentAttempt(
                                UUID.randomUUID(),
                                paymentId,
                                1,
                                "test-idempotency-key",
                                PaymentAttemptStatus.PROCESSING,
                                java.time.Instant.now(),
                                java.time.Instant.now());

                attempt.setAmount(new BigDecimal("125.50"));
                attempt.setCurrency("INR");
                attempt.setPaymentMethod(PaymentMethod.CARD);
                attempt.setProviderOrderId(ORDER_ID);
        }

        @Test
        void verifiesValidCapturedPayment() throws Exception {
                stubProviderPayment(PAYMENT_ID, ORDER_ID, 12550, "INR", "captured");

                GatewayPayment result = gateway.verifyPayment(
                                payment,
                                attempt,
                                PAYMENT_ID,
                                signature(ORDER_ID, PAYMENT_ID));

                assertEquals(PAYMENT_ID, result.paymentId());
                assertEquals(ORDER_ID, result.orderId());
                assertEquals(12550L, result.amountPaise());
                assertEquals("INR", result.currency());
                assertEquals("captured", result.status());

                verify(paymentClient).fetch(PAYMENT_ID);
        }

        @Test
        void verifiesAuthorizedPaymentWithoutMarkingItCaptured() throws Exception {
                stubProviderPayment(PAYMENT_ID, ORDER_ID, 12550, "INR", "authorized");

                GatewayPayment result = gateway.verifyPayment(
                                payment,
                                attempt,
                                PAYMENT_ID,
                                signature(ORDER_ID, PAYMENT_ID));

                assertEquals("authorized", result.status());
                assertEquals(PaymentStatus.PENDING, payment.getStatus());
                assertEquals(PaymentAttemptStatus.PROCESSING, attempt.getStatus());
        }

        @Test
        void rejectsInvalidSignatureBeforeCallingRazorpay() {
                assertThrows(
                                InvalidPaymentSignatureException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                "invalid-signature"));

                verifyNoInteractions(clientFactory);
        }

        @Test
        void rejectsMalformedSignature() {
                assertThrows(
                                InvalidPaymentSignatureException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                "1234"));
        }

        @Test
        void rejectsProviderOrderMismatch() throws Exception {
                stubProviderPayment(
                                PAYMENT_ID,
                                "order_another",
                                12550,
                                "INR",
                                "captured");

                assertThrows(
                                PaymentProviderException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                signature(ORDER_ID, PAYMENT_ID)));
        }

        @Test
        void rejectsProviderAmountMismatch() throws Exception {
                stubProviderPayment(PAYMENT_ID, ORDER_ID, 10000, "INR", "captured");

                assertThrows(
                                PaymentProviderException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                signature(ORDER_ID, PAYMENT_ID)));
        }

        @Test
        void rejectsProviderCurrencyMismatch() throws Exception {
                stubProviderPayment(PAYMENT_ID, ORDER_ID, 12550, "USD", "captured");

                assertThrows(
                                PaymentProviderException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                signature(ORDER_ID, PAYMENT_ID)));
        }

        @Test
        void rejectsFailedProviderPayment() throws Exception {
                stubProviderPayment(PAYMENT_ID, ORDER_ID, 12550, "INR", "failed");

                assertThrows(
                                PaymentProviderException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                signature(ORDER_ID, PAYMENT_ID)));
        }

        @Test
        void rejectsAttemptWithoutProviderOrderId() {
                attempt.setProviderOrderId(null);

                assertThrows(
                                PaymentProviderException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                signature(ORDER_ID, PAYMENT_ID)));

                verifyNoInteractions(clientFactory);
        }

        @Test
        void rejectsMissingKeySecret() {
                properties.getRazorpay().setKeySecret("");

                assertThrows(
                                PaymentProviderException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                signature(ORDER_ID, PAYMENT_ID)));

                verifyNoInteractions(clientFactory);
        }

        @Test
        void rejectsReturnedPaymentIdMismatch() throws Exception {

                when(paymentClient.fetch(PAYMENT_ID))
                                .thenReturn(razorpayPayment);

                when(razorpayPayment.get("id"))
                                .thenReturn("pay_different");

                when(razorpayPayment.get("order_id"))
                                .thenReturn(ORDER_ID);

                when(razorpayPayment.get("amount"))
                                .thenReturn(12550);

                when(razorpayPayment.get("currency"))
                                .thenReturn("INR");

                when(razorpayPayment.get("status"))
                                .thenReturn("captured");

                assertThrows(
                                PaymentProviderException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                signature(ORDER_ID, PAYMENT_ID)));

                verify(paymentClient).fetch(PAYMENT_ID);
        }

        @Test
        void handlesRazorpayFetchFailure() throws Exception {
                when(paymentClient.fetch(PAYMENT_ID))
                                .thenThrow(new com.razorpay.RazorpayException("Provider unavailable"));

                assertThrows(
                                PaymentProviderException.class,
                                () -> gateway.verifyPayment(
                                                payment,
                                                attempt,
                                                PAYMENT_ID,
                                                signature(ORDER_ID, PAYMENT_ID)));
        }

        private void stubProviderPayment(
                        String paymentId,
                        String orderId,
                        int amount,
                        String currency,
                        String status) throws Exception {

                when(paymentClient.fetch(paymentId)).thenReturn(razorpayPayment);

                when(razorpayPayment.get("id")).thenReturn(paymentId);
                when(razorpayPayment.get("order_id")).thenReturn(orderId);
                when(razorpayPayment.get("amount")).thenReturn(amount);
                when(razorpayPayment.get("currency")).thenReturn(currency);
                when(razorpayPayment.get("status")).thenReturn(status);
        }

        private String signature(String orderId, String paymentId) throws Exception {
                String payload = orderId + "|" + paymentId;

                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(
                                KEY_SECRET.getBytes(StandardCharsets.UTF_8),
                                "HmacSHA256"));

                byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));

                return java.util.HexFormat.of().formatHex(hash);
        }
}
