
package com.ridex.payment.gateway;

import org.springframework.stereotype.Component;

import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.entity.PaymentRefund;
import com.ridex.payment.exception.InvalidPaymentSignatureException;
import com.ridex.payment.exception.PaymentProviderException;

@Component
public class MockPaymentGateway implements PaymentGateway {

        @Override
        public GatewayOrder createOrder(Payment payment, PaymentAttempt attempt) {

                long amountPaise = attempt.getAmount()
                                .movePointRight(2)
                                .longValueExact();

                return new GatewayOrder(
                                "mock_order_" + attempt.getId(),
                                amountPaise,
                                attempt.getCurrency(),
                                "created");
        }

        @Override
        public GatewayPayment verifyPayment(
                        Payment payment,
                        PaymentAttempt attempt,
                        String providerPaymentId,
                        String signature) {

                if (!"mock-valid-checkout-signature".equals(signature)) {
                        throw new InvalidPaymentSignatureException(
                                        "Invalid mock checkout signature");
                }

                String expectedPaymentId = "mock_payment_" + attempt.getId();

                if (!expectedPaymentId.equals(providerPaymentId)) {
                        throw new PaymentProviderException(
                                        "Mock payment ID does not match the attempt");
                }

                return new GatewayPayment(
                                providerPaymentId,
                                attempt.getProviderOrderId(),
                                attempt.getAmount().movePointRight(2).longValueExact(),
                                attempt.getCurrency(),
                                "captured");
        }

        @Override
        public GatewayRefund createRefund(
                        Payment payment,
                        PaymentRefund refund) {

                return new GatewayRefund(
                                "mock_refund_" + refund.getId(),
                                payment.getProviderPaymentId(),
                                refund.getAmount().movePointRight(2).longValueExact(),
                                refund.getCurrency(),
                                "processed");
        }
}
