package com.ridex.payment.service.provider;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.dto.PaymentProviderWebhook;
import com.ridex.payment.exception.PaymentProviderException;

class RazorpayPaymentWebhookAdapterTest {

        private RazorpayPaymentWebhookAdapter adapter;

        @BeforeEach
        void setUp() {
                adapter = new RazorpayPaymentWebhookAdapter(
                                new ObjectMapper());
        }

        @Test
        void adaptsPaymentCapturedEvent() {

                Optional<PaymentProviderWebhook> result = adapter.adapt(
                                payload("payment.captured", "captured", null),
                                "evt-123");

                assertTrue(result.isPresent());

                PaymentProviderWebhook webhook = result.get();

                assertEquals("pay_123", webhook.providerPaymentId());
                assertEquals("order_123", webhook.providerOrderId());
                assertEquals("SUCCESS", webhook.status());
                assertEquals("evt-123", webhook.eventId());
                assertEquals("evt-123", webhook.idempotencyKey());
                assertEquals(12550L, webhook.amountPaise());
                assertEquals("INR", webhook.currency());
        }

        @Test
        void adaptsPaymentFailedEventAndFailureReason() {

                Optional<PaymentProviderWebhook> result = adapter.adapt(
                                payload(
                                                "payment.failed",
                                                "failed",
                                                "Insufficient funds"),
                                "evt-456");

                assertTrue(result.isPresent());

                assertEquals("FAILED", result.get().status());

                assertEquals(
                                "Insufficient funds",
                                result.get().failureReason());
        }

        @Test
        void ignoresUnrelatedRazorpayEvents() {

                assertTrue(
                                adapter.adapt(
                                                "{\"event\":\"refund.created\"}",
                                                "evt-refund")
                                                .isEmpty());
        }

        @Test
        void rejectsMissingEventId() {

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adapt(
                                                payload(
                                                                "payment.captured",
                                                                "captured",
                                                                null),
                                                null));
        }

        @Test
        void rejectsMissingPaymentEntity() {

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adapt(
                                                "{\"event\":\"payment.captured\",\"payload\":{}}",
                                                "evt-1"));
        }

        @Test
        void rejectsMissingOrderId() {

                String body = """
                                {
                                  "event":"payment.captured",
                                  "payload":{
                                    "payment":{
                                      "entity":{
                                        "id":"pay_123"
                                      }
                                    }
                                  }
                                }
                                """;

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adapt(body, "evt-1"));
        }

        @Test
        void rejectsMalformedJson() {

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adapt("{bad-json", "evt-1"));
        }

        @Test
        void rejectsMissingPaymentId() {

                String body = """
                                {
                                  "event":"payment.captured",
                                  "payload":{
                                    "payment":{
                                      "entity":{
                                        "order_id":"order_123"
                                      }
                                    }
                                  }
                                }
                                """;

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adapt(body, "evt-1"));
        }

        private String payload(
                        String event,
                        String status,
                        String failure) {

                String failureJson = failure == null
                                ? ""
                                : ",\"error_description\":\"" + failure + "\"";

                return """
                                {
                                  "entity":"event",
                                  "event":"%s",
                                  "payload":{
                                    "payment":{
                                      "entity":{
                                        "id":"pay_123",
                                        "order_id":"order_123",
                                        "amount":12550,
                                        "currency":"INR",
                                        "status":"%s"%s
                                      }
                                    }
                                  }
                                }
                                """.formatted(event, status, failureJson);
        }

        @Test
        void adaptsRefundCreatedEvent() {

                Optional<PaymentProviderRefundWebhook> result = adapter.adaptRefund(
                                refundPayload("refund.created", "pending", null),
                                "evt-refund-1");

                assertTrue(result.isPresent());

                PaymentProviderRefundWebhook webhook = result.get();

                assertEquals("rfnd_123", webhook.providerRefundId());
                assertEquals("pay_123", webhook.providerPaymentId());
                assertEquals("PENDING", webhook.status());
                assertEquals("evt-refund-1", webhook.eventId());
                assertEquals(12550L, webhook.amountPaise());
                assertEquals("INR", webhook.currency());
        }

        @Test
        void adaptsRefundProcessedEvent() {

                Optional<PaymentProviderRefundWebhook> result = adapter.adaptRefund(
                                refundPayload("refund.processed", "processed", null),
                                "evt-refund-2");

                assertTrue(result.isPresent());

                PaymentProviderRefundWebhook webhook = result.get();

                assertEquals("rfnd_123", webhook.providerRefundId());
                assertEquals("pay_123", webhook.providerPaymentId());
                assertEquals("PROCESSED", webhook.status());
        }

        @Test
        void adaptsRefundFailedEventAndFailureReason() {

                Optional<PaymentProviderRefundWebhook> result = adapter.adaptRefund(
                                refundPayload(
                                                "refund.failed",
                                                "failed",
                                                "Insufficient balance"),
                                "evt-refund-3");

                assertTrue(result.isPresent());

                PaymentProviderRefundWebhook webhook = result.get();

                assertEquals("FAILED", webhook.status());
                assertEquals("Insufficient balance", webhook.failureReason());
        }

        @Test
        void ignoresUnrelatedRefundWebhookEvents() {

                assertTrue(
                                adapter.adaptRefund(
                                                "{\"event\":\"payment.captured\"}",
                                                "evt-payment-1")
                                                .isEmpty());
        }

        @Test
        void rejectsRefundWebhookWithMissingEventId() {

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adaptRefund(
                                                refundPayload("refund.processed", "processed", null),
                                                null));
        }

        @Test
        void rejectsRefundWebhookWithMissingRefundEntity() {

                String body = """
                                {
                                  "event":"refund.processed",
                                  "payload":{}
                                }
                                """;

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adaptRefund(body, "evt-refund-4"));
        }

        @Test
        void rejectsRefundWebhookWithMissingRefundId() {

                String body = """
                                {
                                  "event":"refund.processed",
                                  "payload":{
                                    "refund":{
                                      "entity":{
                                        "payment_id":"pay_123",
                                        "amount":12550,
                                        "currency":"INR"
                                      }
                                    }
                                  }
                                }
                                """;

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adaptRefund(body, "evt-refund-5"));
        }

        @Test
        void rejectsRefundWebhookWithMissingPaymentId() {

                String body = """
                                {
                                  "event":"refund.processed",
                                  "payload":{
                                    "refund":{
                                      "entity":{
                                        "id":"rfnd_123",
                                        "amount":12550,
                                        "currency":"INR"
                                      }
                                    }
                                  }
                                }
                                """;

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adaptRefund(body, "evt-refund-6"));
        }

        @Test
        void rejectsMalformedRefundWebhookPayload() {

                assertThrows(
                                PaymentProviderException.class,
                                () -> adapter.adaptRefund("{bad-json", "evt-refund-7"));
        }

        private String refundPayload(
                        String event,
                        String status,
                        String failureReason) {

                String failureJson = failureReason == null
                                ? ""
                                : ",\"error_description\":\"" + failureReason + "\"";

                return """
                                {
                                  "entity":"event",
                                  "event":"%s",
                                  "payload":{
                                    "refund":{
                                      "entity":{
                                        "id":"rfnd_123",
                                        "payment_id":"pay_123",
                                        "amount":12550,
                                        "currency":"INR",
                                        "status":"%s"%s
                                      }
                                    }
                                  }
                                }
                                """.formatted(event, status, failureJson);
        }
}