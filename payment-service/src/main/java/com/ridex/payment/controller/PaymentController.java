package com.ridex.payment.controller;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.dto.request.InitiatePaymentRequest;
import com.ridex.payment.dto.request.VerifyPaymentRequest;
import com.ridex.payment.dto.response.PaymentInitiationResponse;
import com.ridex.payment.dto.response.PaymentResponse;
import com.ridex.payment.dto.response.PaymentVerificationResponse;
import com.ridex.payment.exception.InvalidWebhookSignatureException;
import com.ridex.payment.service.PaymentCheckoutVerificationService;
import com.ridex.payment.service.PaymentRefundWebhookService;
import com.ridex.payment.service.PaymentService;
import com.ridex.payment.service.PaymentWebhookAdapterFactory;
import com.ridex.payment.service.PaymentWebhookService;
import com.ridex.payment.service.PaymentWebhookVerifierFactory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {

        private final PaymentService paymentService;
        private final PaymentWebhookService paymentWebhookService;
        private final PaymentWebhookVerifierFactory webhookVerifierFactory;
        private final PaymentWebhookAdapterFactory webhookAdapterFactory;
        private final PaymentCheckoutVerificationService checkoutVerificationService;
        private final PaymentProperties paymentProperties;
        private final PaymentRefundWebhookService paymentRefundWebhookService;
        private final PaymentMetrics paymentMetrics;

        @GetMapping("/trips/{tripId}")
        public ResponseEntity<PaymentResponse> getPaymentByTrip(
                        @PathVariable UUID tripId) {

                return ResponseEntity.ok(
                                paymentService.getPaymentForAuthenticatedRider(tripId));
        }

        @PostMapping("/webhooks/{provider}")
        @ResponseStatus(HttpStatus.OK)
        public void handleWebhook(
                        @PathVariable String provider,
                        @RequestBody byte[] rawPayload,
                        HttpServletRequest request) {

                String normalizedProvider = provider.toLowerCase(Locale.ROOT);

                paymentMetrics.recordWebhookReceived(normalizedProvider);

                String configuredProvider = paymentProperties.getProvider() == null
                                ? "mock"
                                : paymentProperties.getProvider().toLowerCase(Locale.ROOT);

                if (!normalizedProvider.equals(configuredProvider)) {

                        paymentMetrics.recordWebhookRejected("provider_mismatch");

                        throw new InvalidWebhookSignatureException(
                                        "Webhook provider does not match configured payment provider");
                }

                String signature = "razorpay".equals(normalizedProvider)
                                ? request.getHeader("X-Razorpay-Signature")
                                : request.getHeader("X-Payment-Signature");

                boolean validSignature = webhookVerifierFactory
                                .getVerifier(normalizedProvider)
                                .verify(rawPayload, signature);

                if (!validSignature) {

                        paymentMetrics.recordWebhookRejected("invalid_signature");

                        throw new InvalidWebhookSignatureException(
                                        "Invalid payment provider signature");
                }

                String providerEventId = "razorpay".equals(normalizedProvider)
                                ? request.getHeader("X-Razorpay-Event-Id")
                                : null;

                String payload = new String(
                                rawPayload,
                                StandardCharsets.UTF_8);

                var adapter = webhookAdapterFactory.getAdapter(normalizedProvider);

                adapter.adapt(payload, providerEventId)
                                .ifPresent(paymentWebhookService::process);

                adapter.adaptRefund(payload, providerEventId)
                                .ifPresent(webhook -> paymentRefundWebhookService.process(
                                                webhook,
                                                normalizedProvider,
                                                payload));
        }

        @PostMapping("/{paymentId}/initiate")
        public ResponseEntity<PaymentInitiationResponse> initiatePayment(
                        @PathVariable UUID paymentId,
                        @Valid @RequestBody InitiatePaymentRequest request) {

                return ResponseEntity.ok(
                                paymentService.initiatePayment(
                                                paymentId,
                                                request.paymentMethod()));
        }

        @PostMapping("/{paymentId}/attempts/{attemptId}/verify")
        public ResponseEntity<PaymentVerificationResponse> verifyPayment(
                        @PathVariable UUID paymentId,
                        @PathVariable UUID attemptId,
                        @Valid @RequestBody VerifyPaymentRequest request) {

                return ResponseEntity.ok(
                                checkoutVerificationService.verify(
                                                paymentId,
                                                attemptId,
                                                request.providerOrderId(),
                                                request.providerPaymentId(),
                                                request.signature()));
        }
}