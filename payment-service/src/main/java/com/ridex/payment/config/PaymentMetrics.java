package com.ridex.payment.config;

import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

@Component
public class PaymentMetrics {

    private final MeterRegistry registry;

    private final Counter paymentsSucceeded;
    private final Counter paymentsFailed;
    private final Counter paymentsRefunded;
    private final Timer paymentProcessingDuration;

    public PaymentMetrics(MeterRegistry meterRegistry) {

        this.registry = meterRegistry;

        this.paymentsSucceeded = Counter.builder("ridex.payments.succeeded")
                .description("Number of successful payments")
                .register(registry);

        this.paymentsFailed = Counter.builder("ridex.payments.failed")
                .description("Number of failed payments")
                .register(registry);

        this.paymentsRefunded = Counter.builder("ridex.payments.refunded")
                .description("Number of refunded payments")
                .register(registry);

        this.paymentProcessingDuration = Timer.builder("ridex.payments.processing.duration")
                .description("Duration of payment processing")
                .publishPercentiles(0.50, 0.95, 0.99)
                .register(registry);
    }

    public void recordPaymentSucceeded() {
        paymentsSucceeded.increment();
    }

    public void recordPaymentFailed() {
        paymentsFailed.increment();
    }

    public void recordPaymentRefunded() {
        paymentsRefunded.increment();
    }

    public void recordPaymentProcessingDuration(long duration) {
        paymentProcessingDuration.record(duration, TimeUnit.MILLISECONDS);
    }

    // Webhook metrics

    public void recordWebhookReceived(String provider) {
        registry.counter(
                "ridex.webhooks.received",
                "provider",
                normalizeProvider(provider)).increment();
    }

    public void recordWebhookProcessed(String type) {
        registry.counter(
                "ridex.webhooks.processed",
                "type",
                normalizeType(type)).increment();
    }

    public void recordWebhookDuplicate(String type) {
        registry.counter(
                "ridex.webhooks.duplicates",
                "type",
                normalizeType(type)).increment();
    }

    public void recordWebhookFailed(String type) {
        registry.counter(
                "ridex.webhooks.failed",
                "type",
                normalizeType(type)).increment();
    }

    public void recordWebhookRejected(String reason) {
        registry.counter(
                "ridex.webhooks.rejected",
                "reason",
                normalizeReason(reason)).increment();
    }

    public void recordWebhookProcessingDuration(
            String type,
            long durationNanos) {

        registry.timer(
                "ridex.webhooks.processing.duration",
                "type",
                normalizeType(type))
                .record(durationNanos, TimeUnit.NANOSECONDS);
    }

    // Quarantine metrics

    public void recordQuarantineCreated() {
        registry.counter("ridex.webhooks.quarantine.created").increment();
    }

    public void recordQuarantineDuplicate() {
        registry.counter("ridex.webhooks.quarantine.duplicates").increment();
    }

    public void recordQuarantineResolved() {
        registry.counter("ridex.webhooks.quarantine.resolved").increment();
    }

    public void recordQuarantineExhausted() {
        registry.counter("ridex.webhooks.quarantine.exhausted").increment();
    }

    // Reconciliation metrics

    public void recordReconciliationAttempt() {
        registry.counter("ridex.webhooks.reconciliation.attempts").increment();
    }

    public void recordReconciliationSucceeded() {
        registry.counter("ridex.webhooks.reconciliation.succeeded").increment();
    }

    public void recordReconciliationFailed() {
        registry.counter("ridex.webhooks.reconciliation.failed").increment();
    }

    public void recordReconciliationDuration(long durationNanos) {
        registry.timer("ridex.webhooks.reconciliation.duration")
                .record(durationNanos, TimeUnit.NANOSECONDS);
    }

    // Outbox metrics

    public void recordOutboxPublishAttempt(String eventType) {
        registry.counter(
                "ridex.outbox.publish.attempts",
                "event_type",
                normalizeEventType(eventType)).increment();
    }

    public void recordOutboxPublishSucceeded(String eventType) {
        registry.counter(
                "ridex.outbox.publish.succeeded",
                "event_type",
                normalizeEventType(eventType)).increment();
    }

    public void recordOutboxPublishFailed(String eventType) {
        registry.counter(
                "ridex.outbox.publish.failed",
                "event_type",
                normalizeEventType(eventType)).increment();
    }

    public void recordOutboxPublishDuration(
            String eventType,
            long durationNanos) {

        registry.timer(
                "ridex.outbox.publish.duration",
                "event_type",
                normalizeEventType(eventType))
                .record(durationNanos, TimeUnit.NANOSECONDS);
    }

    private String normalizeProvider(String provider) {
        if (provider == null) {
            return "other";
        }

        return switch (provider.toLowerCase()) {
            case "razorpay" -> "razorpay";
            case "mock" -> "mock";
            default -> "other";
        };
    }

    private String normalizeType(String type) {
        return "refund".equalsIgnoreCase(type) ? "refund" : "payment";
    }

    private String normalizeReason(String reason) {
        if (reason == null) {
            return "other";
        }

        return switch (reason) {
            case "invalid_signature" -> "invalid_signature";
            case "provider_mismatch" -> "provider_mismatch";
            case "invalid_payload" -> "invalid_payload";
            default -> "other";
        };
    }

    private String normalizeEventType(String eventType) {
        if (eventType == null) {
            return "other";
        }

        return switch (eventType) {
            case "PAYMENT_SUCCEEDED",
                    "PAYMENT_FAILED",
                    "PAYMENT_REFUNDED",
                    "PAYMENT_CREATED" ->
                eventType;
            default -> "other";
        };
    }
}