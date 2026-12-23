package com.ridex.payment.service.provider;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.dto.PaymentProviderWebhook;
import com.ridex.payment.exception.PaymentProviderException;
import com.ridex.payment.service.PaymentWebhookAdapter;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class RazorpayPaymentWebhookAdapter implements PaymentWebhookAdapter {

    private final ObjectMapper objectMapper;

    @Override
    public String provider() {
        return "razorpay";
    }

    @Override
    public Optional<PaymentProviderWebhook> adapt(
            String payload,
            String providerEventId) {

        try {
            JsonNode root = objectMapper.readTree(payload);

            String eventType = text(root, "event");

            String status;

            if ("payment.captured".equals(eventType)) {
                status = "SUCCESS";

            } else if ("payment.failed".equals(eventType)) {
                status = "FAILED";

            } else {
                // Ignore unrelated Razorpay event types.
                return Optional.empty();
            }

            if (providerEventId == null
                    || providerEventId.isBlank()) {

                throw new PaymentProviderException(
                        "Razorpay event ID header is required");
            }

            JsonNode entity = root.path("payload")
                    .path("payment")
                    .path("entity");

            if (entity.isMissingNode() || entity.isNull()) {
                throw new PaymentProviderException(
                        "Razorpay payment entity is missing");
            }

            String paymentId = text(entity, "id");
            String orderId = text(entity, "order_id");

            if (paymentId == null || paymentId.isBlank()
                    || orderId == null || orderId.isBlank()) {

                throw new PaymentProviderException(
                        "Razorpay payment/order ID is missing");
            }

            String failureReason = firstNonBlank(
                    text(entity, "error_description"),
                    text(entity, "error_reason"),
                    text(entity, "error_code"));

            JsonNode amountNode = entity.path("amount");

            Long amountPaise = amountNode.isNumber()
                    ? amountNode.longValue()
                    : null;

            String currency = text(entity, "currency");

            return Optional.of(new PaymentProviderWebhook(
                    paymentId,
                    providerEventId,
                    status,
                    providerEventId,
                    failureReason,
                    orderId,
                    amountPaise,
                    currency));

        } catch (PaymentProviderException ex) {
            throw ex;

        } catch (Exception ex) {
            throw new PaymentProviderException(
                    "Invalid Razorpay webhook payload");
        }
    }

    private String text(JsonNode node, String field) {

        JsonNode value = node.path(field);

        return value.isMissingNode() || value.isNull()
                ? null
                : value.asText();
    }

    private String firstNonBlank(String... values) {

        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }

        return null;
    }

    @Override
    public Optional<PaymentProviderRefundWebhook> adaptRefund(
            String payload,
            String providerEventId) {

        try {
            JsonNode root = objectMapper.readTree(payload);
            String eventType = text(root, "event");

            String status = switch (eventType == null ? "" : eventType) {
                case "refund.created" -> "PENDING";
                case "refund.processed" -> "PROCESSED";
                case "refund.failed" -> "FAILED";
                default -> null;
            };

            if (status == null) {
                return Optional.empty();
            }

            if (providerEventId == null || providerEventId.isBlank()) {
                throw new PaymentProviderException(
                        "Razorpay event ID header is required");
            }

            JsonNode entity = root.path("payload")
                    .path("refund")
                    .path("entity");

            if (entity.isMissingNode() || entity.isNull()) {
                throw new PaymentProviderException(
                        "Razorpay refund entity is missing");
            }

            String refundId = text(entity, "id");
            String paymentId = text(entity, "payment_id");

            if (refundId == null || refundId.isBlank()
                    || paymentId == null || paymentId.isBlank()) {
                throw new PaymentProviderException(
                        "Razorpay refund/payment ID is missing");
            }

            JsonNode amountNode = entity.path("amount");

            Long amountPaise = amountNode.isNumber()
                    ? amountNode.longValue()
                    : null;

            String failureReason = firstNonBlank(
                    text(entity, "error_description"),
                    text(entity, "error_reason"),
                    text(entity, "error_code"));

            return Optional.of(new PaymentProviderRefundWebhook(
                    refundId,
                    paymentId,
                    status,
                    providerEventId,
                    amountPaise,
                    text(entity, "currency"),
                    failureReason));

        } catch (PaymentProviderException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PaymentProviderException(
                    "Invalid Razorpay refund webhook payload");
        }
    }
}