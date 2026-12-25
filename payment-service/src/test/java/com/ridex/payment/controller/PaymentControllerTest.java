package com.ridex.payment.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.dto.PaymentMethod;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.dto.PaymentProviderWebhook;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.dto.response.PaymentInitiationResponse;
import com.ridex.payment.dto.response.PaymentResponse;
import com.ridex.payment.dto.response.PaymentVerificationResponse;
import com.ridex.payment.exception.GlobalExceptionHandler;
import com.ridex.payment.exception.InvalidPaymentSignatureException;
import com.ridex.payment.service.PaymentCheckoutVerificationService;
import com.ridex.payment.service.PaymentRefundWebhookService;
import com.ridex.payment.service.PaymentService;
import com.ridex.payment.service.PaymentWebhookAdapter;
import com.ridex.payment.service.PaymentWebhookAdapterFactory;
import com.ridex.payment.service.PaymentWebhookService;
import com.ridex.payment.service.PaymentWebhookVerifier;
import com.ridex.payment.service.PaymentWebhookVerifierFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(PaymentController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class PaymentControllerTest {

        @Autowired
        MockMvc mockMvc;

        @Autowired
        ObjectMapper objectMapper;

        @MockitoBean
        PaymentProperties paymentProperties;

        @MockitoBean
        PaymentService paymentService;

        @MockitoBean
        PaymentWebhookService paymentWebhookService;

        @MockitoBean
        PaymentWebhookVerifier paymentWebhookVerifier;

        @MockitoBean
        PaymentWebhookVerifierFactory webhookVerifierFactory;

        @MockitoBean
        PaymentWebhookAdapterFactory webhookAdapterFactory;

        @MockitoBean
        PaymentWebhookAdapter webhookAdapter;

        @MockitoBean
        PaymentCheckoutVerificationService checkoutVerificationService;

        @MockitoBean
        PaymentRefundWebhookService paymentRefundWebhookService;

        @MockitoBean
        PaymentMetrics paymentMetrics;

        @Test
        void getsPaymentForTrip() throws Exception {

                UUID tripId = UUID.randomUUID();

                when(paymentService.getPaymentForAuthenticatedRider(tripId))
                                .thenReturn(new PaymentResponse(
                                                UUID.randomUUID(),
                                                tripId,
                                                UUID.randomUUID(),
                                                new BigDecimal("100.00"),
                                                "INR",
                                                PaymentStatus.PENDING,
                                                null,
                                                null,
                                                Instant.now(),
                                                Instant.now()));

                mockMvc.perform(
                                get("/api/v1/payments/trips/{tripId}", tripId))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("PENDING"))
                                .andExpect(jsonPath("$.currency").value("INR"));

                verify(paymentService)
                                .getPaymentForAuthenticatedRider(tripId);
        }

        @Test
        void initiatesPayment() throws Exception {

                UUID paymentId = UUID.randomUUID();

                when(paymentService.initiatePayment(
                                paymentId,
                                PaymentMethod.CARD))
                                .thenReturn(new PaymentInitiationResponse(
                                                paymentId,
                                                UUID.randomUUID(),
                                                "provider-1",
                                                "provider-order-1",
                                                "key-1",
                                                10000L,
                                                "INR",
                                                PaymentAttemptStatus.PROCESSING));

                mockMvc.perform(
                                post("/api/v1/payments/{id}/initiate", paymentId)
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("""
                                                                {"paymentMethod":"CARD"}
                                                                """))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.paymentId")
                                                .value(paymentId.toString()))
                                .andExpect(jsonPath("$.attemptId").exists())
                                .andExpect(jsonPath("$.provider").value("provider-1"))
                                .andExpect(jsonPath("$.providerOrderId")
                                                .value("provider-order-1"))
                                .andExpect(jsonPath("$.amountPaise").value(10000))
                                .andExpect(jsonPath("$.currency").value("INR"))
                                .andExpect(jsonPath("$.status").value("PROCESSING"));

                verify(paymentService).initiatePayment(
                                paymentId,
                                PaymentMethod.CARD);
        }

        @Test
        void rejectsInitiationWhenPaymentMethodIsMissing() throws Exception {

                mockMvc.perform(
                                post("/api/v1/payments/{id}/initiate", UUID.randomUUID())
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("{}"))
                                .andExpect(status().isBadRequest());

                verifyNoInteractions(paymentService);
        }

        @Test
        void acceptsWebhookWithValidMockSignature() throws Exception {

                when(paymentProperties.getProvider()).thenReturn("mock");

                when(webhookVerifierFactory.getVerifier("mock"))
                                .thenReturn(paymentWebhookVerifier);

                when(paymentWebhookVerifier.verify(
                                any(byte[].class),
                                eq("mock-valid-signature")))
                                .thenReturn(true);

                when(webhookAdapterFactory.getAdapter("mock"))
                                .thenReturn(webhookAdapter);

                when(webhookAdapter.adapt(anyString(), isNull()))
                                .thenReturn(Optional.of(
                                                new PaymentProviderWebhook(
                                                                "provider-1",
                                                                "idem-1",
                                                                "SUCCESS",
                                                                "evt-1",
                                                                null)));

                mockMvc.perform(
                                post("/api/v1/payments/webhooks/mock")
                                                .header(
                                                                "X-Payment-Signature",
                                                                "mock-valid-signature")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("""
                                                                {
                                                                  "providerPaymentId":"provider-1",
                                                                  "idempotencyKey":"idem-1",
                                                                  "status":"SUCCESS",
                                                                  "eventId":"evt-1",
                                                                  "failureReason":null
                                                                }
                                                                """))
                                .andExpect(status().isOk());

                verify(paymentWebhookService).process(any());
        }

        @Test
        void rejectsWebhookWithInvalidMockSignature() throws Exception {

                when(paymentProperties.getProvider()).thenReturn("mock");

                when(webhookVerifierFactory.getVerifier("mock"))
                                .thenReturn(paymentWebhookVerifier);

                when(paymentWebhookVerifier.verify(
                                any(byte[].class),
                                anyString()))
                                .thenReturn(false);

                mockMvc.perform(
                                post("/api/v1/payments/webhooks/mock")
                                                .header("X-Payment-Signature", "bad-signature")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("{}"))
                                .andExpect(status().isUnauthorized());

                verifyNoInteractions(paymentWebhookService);

                verify(paymentMetrics).recordWebhookReceived("mock");

                verify(paymentMetrics).recordWebhookRejected("invalid_signature");
        }

        @Test
        void acceptsRazorpayWebhookUsingRazorpayHeadersAndAdapter()
                        throws Exception {

                when(paymentProperties.getProvider()).thenReturn("razorpay");

                String payload = """
                                {"event":"payment.captured"}
                                """;

                when(webhookVerifierFactory.getVerifier("razorpay"))
                                .thenReturn(paymentWebhookVerifier);

                when(paymentWebhookVerifier.verify(
                                any(byte[].class),
                                eq("razorpay-signature")))
                                .thenReturn(true);

                when(webhookAdapterFactory.getAdapter("razorpay"))
                                .thenReturn(webhookAdapter);

                when(webhookAdapter.adapt(payload, "evt-razorpay-1"))
                                .thenReturn(Optional.of(
                                                new PaymentProviderWebhook(
                                                                "pay_123",
                                                                "evt-razorpay-1",
                                                                "SUCCESS",
                                                                "evt-razorpay-1",
                                                                null,
                                                                "order_123",
                                                                10000L,
                                                                "INR")));

                mockMvc.perform(
                                post("/api/v1/payments/webhooks/razorpay")
                                                .header(
                                                                "X-Razorpay-Signature",
                                                                "razorpay-signature")
                                                .header(
                                                                "X-Razorpay-Event-Id",
                                                                "evt-razorpay-1")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content(payload))
                                .andExpect(status().isOk());

                verify(paymentWebhookVerifier).verify(
                                any(byte[].class),
                                eq("razorpay-signature"));

                verify(webhookAdapter).adapt(
                                payload,
                                "evt-razorpay-1");

                verify(paymentWebhookService)
                                .process(any(PaymentProviderWebhook.class));

                verifyNoInteractions(paymentRefundWebhookService);
        }

        @Test
        void rejectsWebhookForUnconfiguredProvider() throws Exception {

                when(paymentProperties.getProvider()).thenReturn("razorpay");

                mockMvc.perform(
                                post("/api/v1/payments/webhooks/mock")
                                                .header(
                                                                "X-Payment-Signature",
                                                                "mock-valid-signature")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("{}"))
                                .andExpect(status().isUnauthorized());

                verifyNoInteractions(
                                webhookVerifierFactory,
                                webhookAdapterFactory,
                                paymentWebhookService);
        }

        @Test
        void verifiesCheckoutPayment() throws Exception {

                UUID paymentId = UUID.randomUUID();
                UUID attemptId = UUID.randomUUID();

                when(checkoutVerificationService.verify(
                                eq(paymentId),
                                eq(attemptId),
                                eq("order_test123"),
                                eq("pay_test123"),
                                eq("valid-signature")))
                                .thenReturn(new PaymentVerificationResponse(
                                                paymentId,
                                                attemptId,
                                                "pay_test123",
                                                "captured",
                                                PaymentAttemptStatus.PROCESSING));

                mockMvc.perform(
                                post(
                                                "/api/v1/payments/{paymentId}/attempts/{attemptId}/verify",
                                                paymentId,
                                                attemptId)
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("""
                                                                {
                                                                  "providerOrderId": "order_test123",
                                                                  "providerPaymentId": "pay_test123",
                                                                  "signature": "valid-signature"
                                                                }
                                                                """))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.paymentId")
                                                .value(paymentId.toString()))
                                .andExpect(jsonPath("$.attemptId")
                                                .value(attemptId.toString()))
                                .andExpect(jsonPath("$.providerPaymentId")
                                                .value("pay_test123"))
                                .andExpect(jsonPath("$.providerStatus")
                                                .value("captured"))
                                .andExpect(jsonPath("$.status")
                                                .value("PROCESSING"));

                verify(checkoutVerificationService).verify(
                                paymentId,
                                attemptId,
                                "order_test123",
                                "pay_test123",
                                "valid-signature");
        }

        @Test
        void rejectsCheckoutVerificationWhenOrderIdIsMissing()
                        throws Exception {

                mockMvc.perform(
                                post(
                                                "/api/v1/payments/{paymentId}/attempts/{attemptId}/verify",
                                                UUID.randomUUID(),
                                                UUID.randomUUID())
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("""
                                                                {
                                                                  "providerPaymentId": "pay_test123",
                                                                  "signature": "valid-signature"
                                                                }
                                                                """))
                                .andExpect(status().isBadRequest());

                verifyNoInteractions(checkoutVerificationService);
        }

        @Test
        void rejectsCheckoutVerificationWhenPaymentIdIsMissing()
                        throws Exception {

                mockMvc.perform(
                                post(
                                                "/api/v1/payments/{paymentId}/attempts/{attemptId}/verify",
                                                UUID.randomUUID(),
                                                UUID.randomUUID())
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("""
                                                                {
                                                                  "providerOrderId": "order_test123",
                                                                  "signature": "valid-signature"
                                                                }
                                                                """))
                                .andExpect(status().isBadRequest());

                verifyNoInteractions(checkoutVerificationService);
        }

        @Test
        void rejectsCheckoutVerificationWhenSignatureIsMissing()
                        throws Exception {

                mockMvc.perform(
                                post(
                                                "/api/v1/payments/{paymentId}/attempts/{attemptId}/verify",
                                                UUID.randomUUID(),
                                                UUID.randomUUID())
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("""
                                                                {
                                                                  "providerOrderId": "order_test123",
                                                                  "providerPaymentId": "pay_test123"
                                                                }
                                                                """))
                                .andExpect(status().isBadRequest());

                verifyNoInteractions(checkoutVerificationService);
        }

        @Test
        void rejectsCheckoutVerificationWhenSignatureIsInvalid()
                        throws Exception {

                UUID paymentId = UUID.randomUUID();
                UUID attemptId = UUID.randomUUID();

                when(checkoutVerificationService.verify(
                                any(),
                                any(),
                                anyString(),
                                anyString(),
                                anyString()))
                                .thenThrow(new InvalidPaymentSignatureException(
                                                "Invalid checkout signature"));

                mockMvc.perform(
                                post(
                                                "/api/v1/payments/{paymentId}/attempts/{attemptId}/verify",
                                                paymentId,
                                                attemptId)
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("""
                                                                {
                                                                  "providerOrderId": "order_test123",
                                                                  "providerPaymentId": "pay_test123",
                                                                  "signature": "invalid-signature"
                                                                }
                                                                """))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.code")
                                                .value("INVALID_PAYMENT_SIGNATURE"));

                verify(checkoutVerificationService).verify(
                                eq(paymentId),
                                eq(attemptId),
                                eq("order_test123"),
                                eq("pay_test123"),
                                eq("invalid-signature"));
        }

        @Test
        void acceptsRazorpayRefundWebhookAndProcessesRefund() throws Exception {

                when(paymentProperties.getProvider()).thenReturn("razorpay");

                String payload = """
                                {
                                  "event":"refund.processed"
                                }
                                """;

                PaymentProviderRefundWebhook refundWebhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-1",
                                12550L,
                                "INR",
                                null);

                when(webhookVerifierFactory.getVerifier("razorpay"))
                                .thenReturn(paymentWebhookVerifier);

                when(paymentWebhookVerifier.verify(
                                any(byte[].class),
                                eq("razorpay-signature")))
                                .thenReturn(true);

                when(webhookAdapterFactory.getAdapter("razorpay"))
                                .thenReturn(webhookAdapter);

                when(webhookAdapter.adapt(payload, "evt-refund-1"))
                                .thenReturn(Optional.empty());

                when(webhookAdapter.adaptRefund(payload, "evt-refund-1"))
                                .thenReturn(Optional.of(
                                                refundWebhook));

                mockMvc.perform(
                                post("/api/v1/payments/webhooks/razorpay")
                                                .header(
                                                                "X-Razorpay-Signature",
                                                                "razorpay-signature")
                                                .header(
                                                                "X-Razorpay-Event-Id",
                                                                "evt-refund-1")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content(payload))
                                .andExpect(status().isOk());

                verify(webhookAdapter).adaptRefund(
                                payload,
                                "evt-refund-1");

                verify(paymentRefundWebhookService).process(
                                eq(refundWebhook),
                                eq("razorpay"),
                                eq(payload));

                verifyNoInteractions(paymentWebhookService);
        }

        @Test
        void routesRazorpayRefundWebhookWithRawPayloadToQuarantineAwareService()
                        throws Exception {

                when(paymentProperties.getProvider()).thenReturn("razorpay");

                String payload = """
                                {"event":"refund.processed"}
                                """;

                PaymentProviderRefundWebhook refundWebhook = new PaymentProviderRefundWebhook(
                                "rfnd_123",
                                "pay_123",
                                "PROCESSED",
                                "evt-refund-1",
                                12550L,
                                "INR",
                                null);

                when(webhookVerifierFactory.getVerifier("razorpay"))
                                .thenReturn(paymentWebhookVerifier);

                when(paymentWebhookVerifier.verify(
                                any(byte[].class),
                                eq("razorpay-signature")))
                                .thenReturn(true);

                when(webhookAdapterFactory.getAdapter("razorpay"))
                                .thenReturn(webhookAdapter);

                when(webhookAdapter.adapt(payload, "evt-refund-1"))
                                .thenReturn(Optional.empty());

                when(webhookAdapter.adaptRefund(payload, "evt-refund-1"))
                                .thenReturn(Optional.of(refundWebhook));

                mockMvc.perform(
                                post("/api/v1/payments/webhooks/razorpay")
                                                .header("X-Razorpay-Signature", "razorpay-signature")
                                                .header("X-Razorpay-Event-Id", "evt-refund-1")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content(payload))
                                .andExpect(status().isOk());

                verify(paymentRefundWebhookService).process(
                                refundWebhook,
                                "razorpay",
                                payload);
        }
}