package com.ridex.payment.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class PaymentMetricsTest {

    @Test
    void recordsExistingPaymentMetrics() {

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PaymentMetrics metrics = new PaymentMetrics(registry);

        metrics.recordPaymentSucceeded();
        metrics.recordPaymentFailed();
        metrics.recordPaymentRefunded();
        metrics.recordPaymentProcessingDuration(250);

        assertEquals(
                1.0,
                registry.get("ridex.payments.succeeded").counter().count());

        assertEquals(
                1.0,
                registry.get("ridex.payments.failed").counter().count());

        assertEquals(
                1.0,
                registry.get("ridex.payments.refunded").counter().count());

        assertEquals(
                1L,
                registry.get("ridex.payments.processing.duration").timer().count());
    }

    @Test
    void recordsWebhookMetrics() {

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PaymentMetrics metrics = new PaymentMetrics(registry);

        metrics.recordWebhookReceived("razorpay");
        metrics.recordWebhookProcessed("refund");
        metrics.recordWebhookDuplicate("refund");
        metrics.recordWebhookFailed("payment");
        metrics.recordWebhookRejected("invalid_signature");
        metrics.recordWebhookProcessingDuration("refund", 250_000_000L);

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.received")
                        .tag("provider", "razorpay")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.processed")
                        .tag("type", "refund")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.duplicates")
                        .tag("type", "refund")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.failed")
                        .tag("type", "payment")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.rejected")
                        .tag("reason", "invalid_signature")
                        .counter()
                        .count());

        assertEquals(
                1L,
                registry.get("ridex.webhooks.processing.duration")
                        .tag("type", "refund")
                        .timer()
                        .count());
    }

    @Test
    void recordsQuarantineMetrics() {

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PaymentMetrics metrics = new PaymentMetrics(registry);

        metrics.recordQuarantineCreated();
        metrics.recordQuarantineDuplicate();
        metrics.recordQuarantineResolved();
        metrics.recordQuarantineExhausted();

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.quarantine.created")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.quarantine.duplicates")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.quarantine.resolved")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.quarantine.exhausted")
                        .counter()
                        .count());
    }

    @Test
    void recordsReconciliationMetrics() {

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PaymentMetrics metrics = new PaymentMetrics(registry);

        metrics.recordReconciliationAttempt();
        metrics.recordReconciliationSucceeded();
        metrics.recordReconciliationFailed();
        metrics.recordReconciliationDuration(100_000_000L);

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.reconciliation.attempts")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.reconciliation.succeeded")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.reconciliation.failed")
                        .counter()
                        .count());

        assertEquals(
                1L,
                registry.get("ridex.webhooks.reconciliation.duration")
                        .timer()
                        .count());
    }

    @Test
    void recordsOutboxMetrics() {

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PaymentMetrics metrics = new PaymentMetrics(registry);

        metrics.recordOutboxPublishAttempt("PAYMENT_SUCCEEDED");
        metrics.recordOutboxPublishSucceeded("PAYMENT_SUCCEEDED");
        metrics.recordOutboxPublishFailed("PAYMENT_FAILED");
        metrics.recordOutboxPublishDuration(
                "PAYMENT_SUCCEEDED",
                200_000_000L);

        assertEquals(
                1.0,
                registry.get("ridex.outbox.publish.attempts")
                        .tag("event_type", "PAYMENT_SUCCEEDED")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.outbox.publish.succeeded")
                        .tag("event_type", "PAYMENT_SUCCEEDED")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.outbox.publish.failed")
                        .tag("event_type", "PAYMENT_FAILED")
                        .counter()
                        .count());

        assertEquals(
                1L,
                registry.get("ridex.outbox.publish.duration")
                        .tag("event_type", "PAYMENT_SUCCEEDED")
                        .timer()
                        .count());
    }

    @Test
    void normalizesUnrecognizedMetricLabels() {

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PaymentMetrics metrics = new PaymentMetrics(registry);

        metrics.recordWebhookReceived("attacker-controlled-provider");
        metrics.recordWebhookProcessed("some-arbitrary-event");
        metrics.recordOutboxPublishAttempt("some-arbitrary-event");

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.received")
                        .tag("provider", "other")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.webhooks.processed")
                        .tag("type", "payment")
                        .counter()
                        .count());

        assertEquals(
                1.0,
                registry.get("ridex.outbox.publish.attempts")
                        .tag("event_type", "other")
                        .counter()
                        .count());
    }
}