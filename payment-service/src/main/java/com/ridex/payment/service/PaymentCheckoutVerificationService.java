package com.ridex.payment.service;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.ridex.payment.dto.response.PaymentVerificationResponse;
import com.ridex.payment.gateway.GatewayPayment;
import com.ridex.payment.gateway.PaymentGatewayFactory;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PaymentCheckoutVerificationService {

        private final PaymentAttemptPreparationService preparationService;
        private final PaymentAttemptFinalizationService finalizationService;
        private final PaymentGatewayFactory gatewayFactory;

        public PaymentVerificationResponse verify(
                        UUID paymentId,
                        UUID attemptId,
                        String providerOrderId,
                        String providerPaymentId,
                        String signature) {

                PaymentAttemptContext context = preparationService.prepareForVerification(
                                paymentId,
                                attemptId,
                                providerOrderId);

                GatewayPayment verified = gatewayFactory.getGateway().verifyPayment(
                                context.payment(),
                                context.attempt(),
                                providerPaymentId,
                                signature);

                finalizationService.attachProviderPayment(
                                paymentId,
                                attemptId,
                                verified.paymentId());

                return new PaymentVerificationResponse(
                                paymentId,
                                attemptId,
                                verified.paymentId(),
                                verified.status(),
                                context.attempt().getStatus());
        }
}