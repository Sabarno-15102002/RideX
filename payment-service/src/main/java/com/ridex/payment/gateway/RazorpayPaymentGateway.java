package com.ridex.payment.gateway;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.json.JSONObject;
import org.springframework.stereotype.Component;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Refund;
import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentAttempt;
import com.ridex.payment.entity.PaymentRefund;
import com.ridex.payment.exception.InvalidPaymentSignatureException;
import com.ridex.payment.exception.PaymentProviderException;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class RazorpayPaymentGateway implements PaymentGateway {

    private final RazorpayClientFactory clientFactory;
    private final PaymentProperties properties;

    @Override
    public GatewayOrder createOrder(Payment payment, PaymentAttempt attempt) {

        String currency = attempt.getCurrency();
        String configuredCurrency = properties.getRazorpay().getCurrency();

        if (!currency.equalsIgnoreCase(configuredCurrency)) {
            throw new PaymentProviderException(
                    "Payment currency does not match Razorpay configuration");
        }

        long amountPaise = toPaise(attempt.getAmount());

        try {
            RazorpayClient client = clientFactory.createClient();

            JSONObject request = new JSONObject();
            request.put("amount", amountPaise);
            request.put("currency", currency);
            request.put("receipt", attempt.getId().toString());
            request.put("partial_payment", false);

            JSONObject notes = new JSONObject();
            notes.put("ridex_payment_id", payment.getId().toString());
            notes.put("ridex_attempt_id", attempt.getId().toString());
            notes.put("ridex_trip_id", payment.getTripId().toString());

            request.put("notes", notes);

            Order order = client.orders.create(request);

            String orderId = order.get("id").toString();
            long returnedAmount = ((Number) order.get("amount")).longValue();
            String returnedCurrency = order.get("currency").toString();
            String status = order.get("status").toString();

            if (!orderId.startsWith("order_")
                    || returnedAmount != amountPaise
                    || !currency.equalsIgnoreCase(returnedCurrency)) {
                throw new PaymentProviderException(
                        "Razorpay returned an unexpected order response");
            }

            return new GatewayOrder(
                    orderId,
                    returnedAmount,
                    returnedCurrency,
                    status);

        } catch (RazorpayException ex) {
            throw new PaymentProviderException(
                    "Unable to create Razorpay order");
        }
    }

    private long toPaise(BigDecimal amount) {

        if (amount == null || amount.signum() <= 0) {
            throw new PaymentProviderException(
                    "Payment amount must be greater than zero");
        }

        try {
            return amount.movePointRight(2).longValueExact();
        } catch (ArithmeticException ex) {
            throw new PaymentProviderException(
                    "Payment amount has invalid precision");
        }
    }

    @Override
    public GatewayPayment verifyPayment(
            Payment payment,
            PaymentAttempt attempt,
            String providerPaymentId,
            String signature) {

        String orderId = attempt.getProviderOrderId();

        if (orderId == null || orderId.isBlank()) {
            throw new PaymentProviderException(
                    "Payment attempt has no provider order ID");
        }

        verifyCheckoutSignature(orderId, providerPaymentId, signature);

        try {
            RazorpayClient client = clientFactory.createClient();

            com.razorpay.Payment razorpayPayment = client.payments.fetch(providerPaymentId);

            String returnedPaymentId = razorpayPayment.get("id").toString();

            String returnedOrderId = razorpayPayment.get("order_id").toString();

            long returnedAmount = ((Number) razorpayPayment.get("amount")).longValue();

            String returnedCurrency = razorpayPayment.get("currency").toString();

            String status = razorpayPayment.get("status").toString();

            long expectedAmount = toPaise(attempt.getAmount());

            if (!providerPaymentId.equals(returnedPaymentId)
                    || !orderId.equals(returnedOrderId)
                    || returnedAmount != expectedAmount
                    || !attempt.getCurrency().equalsIgnoreCase(returnedCurrency)) {

                throw new PaymentProviderException(
                        "Razorpay payment details do not match the payment attempt");
            }

            if (!"authorized".equalsIgnoreCase(status)
                    && !"captured".equalsIgnoreCase(status)) {

                throw new PaymentProviderException(
                        "Razorpay payment is not in a verifiable state: " + status);
            }

            return new GatewayPayment(
                    returnedPaymentId,
                    returnedOrderId,
                    returnedAmount,
                    returnedCurrency,
                    status);

        } catch (RazorpayException ex) {
            throw new PaymentProviderException(
                    "Unable to fetch Razorpay payment details");
        }
    }

    private void verifyCheckoutSignature(
            String orderId,
            String paymentId,
            String actualSignature) {

        String secret = properties.getRazorpay().getKeySecret();

        if (secret == null || secret.isBlank()) {
            throw new PaymentProviderException(
                    "Razorpay Key Secret is not configured");
        }

        if (actualSignature == null
                || !actualSignature.matches("[0-9a-fA-F]{64}")) {

            throw new InvalidPaymentSignatureException(
                    "Invalid Razorpay checkout signature format");
        }

        try {
            String payload = orderId + "|" + paymentId;

            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(new SecretKeySpec(
                    secret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"));

            byte[] expected = mac.doFinal(
                    payload.getBytes(StandardCharsets.UTF_8));

            byte[] actual = HexFormat.of().parseHex(actualSignature);

            if (!MessageDigest.isEqual(expected, actual)) {
                throw new InvalidPaymentSignatureException(
                        "Razorpay checkout signature verification failed");
            }

        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException(
                    "Unable to initialize HmacSHA256 signature verification", ex);
        }
    }

    @Override
    public GatewayRefund createRefund(
            Payment payment,
            PaymentRefund refund) {

        if (payment.getProviderPaymentId() == null
                || payment.getProviderPaymentId().isBlank()) {
            throw new PaymentProviderException(
                    "Payment has no Razorpay payment ID");
        }

        if (payment.getStatus() != com.ridex.payment.dto.PaymentStatus.SUCCESS
                && payment.getStatus() != com.ridex.payment.dto.PaymentStatus.REFUND_PENDING) {
            throw new PaymentProviderException(
                    "Only successful payments can be refunded");
        }

        long amountPaise = toPaise(refund.getAmount());

        try {
            RazorpayClient client = clientFactory.createClient();

            JSONObject request = new JSONObject();
            request.put("amount", amountPaise);
            request.put("speed", "normal");
            request.put("receipt", refund.getReceipt());

            JSONObject notes = new JSONObject();
            notes.put("ridex_payment_id", payment.getId().toString());
            notes.put("ridex_refund_id", refund.getId().toString());
            notes.put("ridex_trip_id", payment.getTripId().toString());

            request.put("notes", notes);

            Refund razorpayRefund = client.payments.refund(
                    payment.getProviderPaymentId(),
                    request);

            String refundId = razorpayRefund.get("id").toString();
            String returnedPaymentId = razorpayRefund.get("payment_id").toString();
            long returnedAmount = ((Number) razorpayRefund.get("amount")).longValue();
            String returnedCurrency = razorpayRefund.get("currency").toString();
            String status = razorpayRefund.get("status").toString();

            if (!refundId.startsWith("rfnd_")
                    || !payment.getProviderPaymentId().equals(returnedPaymentId)
                    || returnedAmount != amountPaise
                    || !refund.getCurrency().equalsIgnoreCase(returnedCurrency)) {

                throw new PaymentProviderException(
                        "Razorpay returned an unexpected refund response");
            }

            return new GatewayRefund(
                    refundId,
                    returnedPaymentId,
                    returnedAmount,
                    returnedCurrency,
                    status);

        } catch (RazorpayException ex) {
            throw new PaymentProviderException(
                    "Unable to create Razorpay refund");
        }
    }
}
