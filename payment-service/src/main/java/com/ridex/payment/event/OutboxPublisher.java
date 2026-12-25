package com.ridex.payment.event;

import java.time.Instant;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.entity.OutboxEvent;
import com.ridex.payment.repository.OutboxEventRepository;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class OutboxPublisher {

    private static final String PAYMENT_SUCCEEDED_TOPIC = "payment.succeeded";
    private static final String PAYMENT_FAILED_TOPIC = "payment.failed";
    private static final String PAYMENT_REFUNDED_TOPIC = "payment.refunded";
    private static final String PAYMENT_CREATED_TOPIC = "payment.created";

    private final OutboxEventRepository outboxEventRepository;
    private final PaymentMetrics paymentMetrics;

    @Qualifier("outboxKafkaTemplate")
    private final KafkaTemplate<String, String> kafkaTemplate;

    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            PaymentMetrics paymentMetrics,
            @Qualifier("outboxKafkaTemplate") KafkaTemplate<String, String> kafkaTemplate) {
        this.outboxEventRepository = outboxEventRepository;
        this.paymentMetrics = paymentMetrics;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Scheduled(fixedDelayString = "${outbox.publisher.fixed-delay-ms:1000}")
    public void publishEvents() {

        List<OutboxEvent> events = outboxEventRepository
                .findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();

        for (OutboxEvent event : events) {
            publish(event);
        }
    }

    private void publish(OutboxEvent event) {

        String topic;
        String eventType = event.getEventType();

        switch (eventType) {

            case "PAYMENT_SUCCEEDED":
                topic = PAYMENT_SUCCEEDED_TOPIC;
                break;

            case "PAYMENT_FAILED":
                topic = PAYMENT_FAILED_TOPIC;
                break;

            case "PAYMENT_REFUNDED":
                topic = PAYMENT_REFUNDED_TOPIC;
                break;

            case "PAYMENT_CREATED":
                topic = PAYMENT_CREATED_TOPIC;
                break;

            default:
                topic = PAYMENT_FAILED_TOPIC;
                break;
        }

        long startedAt = System.nanoTime();

        paymentMetrics.recordOutboxPublishAttempt(eventType);

        try {

            kafkaTemplate.send(
                    topic,
                    event.getAggregateId().toString(),
                    event.getPayload()).whenComplete((result, exception) -> {

                        long duration = System.nanoTime() - startedAt;

                        if (exception != null) {

                            paymentMetrics.recordOutboxPublishFailed(eventType);

                            log.error(
                                    "Failed to publish outbox event: {}",
                                    event.getId(),
                                    exception);

                        } else {

                            try {

                                markAsPublished(event);

                                paymentMetrics.recordOutboxPublishSucceeded(eventType);

                            } catch (Exception ex) {

                                paymentMetrics.recordOutboxPublishFailed(eventType);

                                log.error(
                                        "Kafka acknowledged event but marking outbox record failed: {}",
                                        event.getId(),
                                        ex);
                            }
                        }

                        paymentMetrics.recordOutboxPublishDuration(
                                eventType,
                                duration);
                    });

        } catch (Exception ex) {

            paymentMetrics.recordOutboxPublishFailed(eventType);

            paymentMetrics.recordOutboxPublishDuration(
                    eventType,
                    System.nanoTime() - startedAt);

            log.error(
                    "Failed to send outbox event: {}",
                    event.getId(),
                    ex);
        }
    }

    private void markAsPublished(OutboxEvent event) {

        event.setPublishedAt(Instant.now());

        outboxEventRepository.save(event);

        log.info(
                "Published outbox event for {}: {}",
                event.getEventType(),
                event.getId());
    }
}