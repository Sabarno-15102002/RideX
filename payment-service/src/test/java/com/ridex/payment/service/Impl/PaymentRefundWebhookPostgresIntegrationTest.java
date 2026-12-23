package com.ridex.payment.service.Impl;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.dto.PaymentRefundStatus;
import com.ridex.payment.dto.PaymentStatus;
import com.ridex.payment.entity.Payment;
import com.ridex.payment.entity.PaymentRefund;
import com.ridex.payment.repository.OutboxEventRepository;
import com.ridex.payment.repository.PaymentProviderEventRepository;
import com.ridex.payment.repository.PaymentRefundRepository;
import com.ridex.payment.repository.PaymentRepository;
import com.ridex.payment.event.EventSerializer;
import com.ridex.payment.exception.PaymentProviderException;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.service.RefundFinalizationService;
import com.ridex.payment.service.UnmatchedWebhookQuarantineService;
import com.ridex.payment.service.util.OutboxEventService;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@DataJpaTest(properties = {
                "spring.jpa.hibernate.ddl-auto=validate",
                "spring.flyway.enabled=true"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({
                PaymentRefundWebhookServiceImpl.class,
                PaymentRefundWebhookProcessor.class,
                UnmatchedWebhookQuarantineService.class,
                RefundFinalizationService.class,
                OutboxEventService.class,
                EventSerializer.class,
                PaymentRefundWebhookPostgresIntegrationTest.TestConfig.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PaymentRefundWebhookPostgresIntegrationTest {

        @Container
        static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
                registry.add("spring.datasource.url", postgres::getJdbcUrl);
                registry.add("spring.datasource.username", postgres::getUsername);
                registry.add("spring.datasource.password", postgres::getPassword);
        }

        @TestConfiguration
        static class TestConfig {

                @Bean
                PaymentMetrics paymentMetrics() {
                        return new PaymentMetrics(new SimpleMeterRegistry());
                }

                @Bean
                ObjectMapper objectMapper() {
                        return new ObjectMapper().findAndRegisterModules();
                }
        }

        @Autowired
        PaymentRefundWebhookServiceImpl service;

        @Autowired
        PaymentRepository paymentRepository;

        @Autowired
        PaymentRefundRepository refundRepository;

        @Autowired
        PaymentProviderEventRepository providerEventRepository;

        @Autowired
        OutboxEventRepository outboxEventRepository;

        @Test
        void concurrentDuplicateWebhookIsProcessedOnlyOnce()
                        throws Exception {

                Fixture fixture = createFixture();

                PaymentProviderRefundWebhook webhook = webhook(
                                fixture,
                                "evt-concurrent-1",
                                "PROCESSED");

                runConcurrently(
                                () -> service.process(webhook),
                                () -> service.process(webhook));

                assertEquals(
                                PaymentRefundStatus.PROCESSED,
                                refundRepository.findById(fixture.refundId())
                                                .orElseThrow()
                                                .getStatus());

                assertEquals(
                                PaymentStatus.REFUNDED,
                                paymentRepository.findById(fixture.paymentId())
                                                .orElseThrow()
                                                .getStatus());

                assertTrue(
                                providerEventRepository.existsById("evt-concurrent-1"));

                long refundedEvents = outboxEventRepository.findAll()
                                .stream()
                                .filter(event -> fixture.paymentId().equals(event.getAggregateId()))
                                .filter(event -> "PAYMENT_REFUNDED".equals(event.getEventType()))
                                .count();

                assertEquals(1, refundedEvents);
        }

        @Test
        void concurrentProcessedEventsCreateOnlyOneRefundedOutboxEvent()
                        throws Exception {

                Fixture fixture = createFixture();

                runConcurrently(
                                () -> service.process(webhook(
                                                fixture,
                                                "evt-processed-1",
                                                "PROCESSED")),
                                () -> service.process(webhook(
                                                fixture,
                                                "evt-processed-2",
                                                "PROCESSED")));

                assertEquals(
                                PaymentRefundStatus.PROCESSED,
                                refundRepository.findById(fixture.refundId())
                                                .orElseThrow()
                                                .getStatus());

                assertEquals(
                                PaymentStatus.REFUNDED,
                                paymentRepository.findById(fixture.paymentId())
                                                .orElseThrow()
                                                .getStatus());

                assertTrue(
                                providerEventRepository.existsById("evt-processed-1"));

                assertTrue(
                                providerEventRepository.existsById("evt-processed-2"));

                long refundedEvents = outboxEventRepository.findAll()
                                .stream()
                                .filter(event -> fixture.paymentId().equals(event.getAggregateId()))
                                .filter(event -> "PAYMENT_REFUNDED".equals(event.getEventType()))
                                .count();

                assertEquals(1, refundedEvents);
        }

        @Test
        void delayedCreatedEventDoesNotRevertProcessedRefund() {

                Fixture fixture = createFixture();

                service.process(webhook(
                                fixture,
                                "evt-processed-3",
                                "PROCESSED"));

                service.process(webhook(
                                fixture,
                                "evt-created-3",
                                "PENDING"));

                assertEquals(
                                PaymentRefundStatus.PROCESSED,
                                refundRepository.findById(fixture.refundId())
                                                .orElseThrow()
                                                .getStatus());

                assertEquals(
                                PaymentStatus.REFUNDED,
                                paymentRepository.findById(fixture.paymentId())
                                                .orElseThrow()
                                                .getStatus());

                assertTrue(
                                providerEventRepository.existsById("evt-processed-3"));

                assertTrue(
                                providerEventRepository.existsById("evt-created-3"));

                long refundedEvents = outboxEventRepository.findAll()
                                .stream()
                                .filter(event -> fixture.paymentId().equals(event.getAggregateId()))
                                .filter(event -> "PAYMENT_REFUNDED".equals(event.getEventType()))
                                .count();

                assertEquals(1, refundedEvents);
        }

        @Test
        void failedRefundRestoresPaymentAndPersistsFailureReason() {

                Fixture fixture = createFixture();

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                fixture.providerRefundId(),
                                fixture.providerPaymentId(),
                                "FAILED",
                                "evt-refund-failed",
                                12550L,
                                "INR",
                                "Insufficient balance");

                service.process(webhook);

                PaymentRefund storedRefund = refundRepository
                                .findById(fixture.refundId())
                                .orElseThrow();

                Payment storedPayment = paymentRepository
                                .findById(fixture.paymentId())
                                .orElseThrow();

                assertEquals(
                                PaymentRefundStatus.FAILED,
                                storedRefund.getStatus());

                assertEquals(
                                "Insufficient balance",
                                storedRefund.getFailureReason());

                assertEquals(
                                PaymentStatus.SUCCESS,
                                storedPayment.getStatus());

                assertTrue(
                                providerEventRepository.existsById("evt-refund-failed"));

                assertEquals(
                                0,
                                outboxEventRepository.findAll().stream()
                                                .filter(event -> fixture.paymentId()
                                                                .equals(event.getAggregateId()))
                                                .filter(event -> "PAYMENT_REFUNDED"
                                                                .equals(event.getEventType()))
                                                .count());
        }

        @Test
        void failedRefundCanRecoverToProcessedAndPublishOnce() {

                Fixture fixture = createFixture();

                service.process(new PaymentProviderRefundWebhook(
                                fixture.providerRefundId(),
                                fixture.providerPaymentId(),
                                "FAILED",
                                "evt-refund-failed-recovery",
                                12550L,
                                "INR",
                                "Temporary provider failure"));

                service.process(new PaymentProviderRefundWebhook(
                                fixture.providerRefundId(),
                                fixture.providerPaymentId(),
                                "PROCESSED",
                                "evt-refund-processed-recovery",
                                12550L,
                                "INR",
                                null));

                PaymentRefund storedRefund = refundRepository
                                .findById(fixture.refundId())
                                .orElseThrow();

                Payment storedPayment = paymentRepository
                                .findById(fixture.paymentId())
                                .orElseThrow();

                assertEquals(
                                PaymentRefundStatus.PROCESSED,
                                storedRefund.getStatus());

                assertNull(storedRefund.getFailureReason());

                assertEquals(
                                PaymentStatus.REFUNDED,
                                storedPayment.getStatus());

                long refundedEvents = outboxEventRepository.findAll().stream()
                                .filter(event -> fixture.paymentId()
                                                .equals(event.getAggregateId()))
                                .filter(event -> "PAYMENT_REFUNDED"
                                                .equals(event.getEventType()))
                                .count();

                assertEquals(1, refundedEvents);
        }

        @Test
        void incorrectRefundAmountRollsBackWebhookEventClaim() {

                Fixture fixture = createFixture();

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                fixture.providerRefundId(),
                                fixture.providerPaymentId(),
                                "PROCESSED",
                                "evt-invalid-refund-amount",
                                10000L,
                                "INR",
                                null);

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.process(webhook));

                assertFalse(
                                providerEventRepository.existsById(
                                                "evt-invalid-refund-amount"));

                assertEquals(
                                PaymentRefundStatus.REQUESTED,
                                refundRepository.findById(fixture.refundId())
                                                .orElseThrow()
                                                .getStatus());

                assertEquals(
                                PaymentStatus.REFUND_PENDING,
                                paymentRepository.findById(fixture.paymentId())
                                                .orElseThrow()
                                                .getStatus());
        }

        @Test
        void incorrectRefundCurrencyRollsBackWebhookEventClaim() {

                Fixture fixture = createFixture();

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                fixture.providerRefundId(),
                                fixture.providerPaymentId(),
                                "PROCESSED",
                                "evt-invalid-refund-currency",
                                12550L,
                                "USD",
                                null);

                assertThrows(
                                PaymentProviderException.class,
                                () -> service.process(webhook));

                assertFalse(
                                providerEventRepository.existsById(
                                                "evt-invalid-refund-currency"));

                assertEquals(
                                PaymentRefundStatus.REQUESTED,
                                refundRepository.findById(fixture.refundId())
                                                .orElseThrow()
                                                .getStatus());
        }

        @Test
        void unknownProviderPaymentIdRollsBackWebhookEventClaim() {

                Fixture fixture = createFixture();

                PaymentProviderRefundWebhook webhook = new PaymentProviderRefundWebhook(
                                fixture.providerRefundId(),
                                "pay_unknown",
                                "PROCESSED",
                                "evt-unknown-refund",
                                12550L,
                                "INR",
                                null);

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> service.process(webhook));

                assertFalse(
                                providerEventRepository.existsById(
                                                "evt-unknown-refund"));

                assertEquals(
                                PaymentRefundStatus.REQUESTED,
                                refundRepository.findById(fixture.refundId())
                                                .orElseThrow()
                                                .getStatus());

                assertEquals(
                                PaymentStatus.REFUND_PENDING,
                                paymentRepository.findById(fixture.paymentId())
                                                .orElseThrow()
                                                .getStatus());
        }

        private Fixture createFixture() {

                Instant now = Instant.now();

                Payment payment = new Payment();
                payment.setTripId(UUID.randomUUID());
                payment.setRiderId(UUID.randomUUID());
                payment.setAmount(new BigDecimal("125.50"));
                payment.setCurrency("INR");
                payment.setStatus(PaymentStatus.REFUND_PENDING);
                payment.setProviderPaymentId("pay_" + UUID.randomUUID());
                payment.setIdempotencyKey("payment:" + UUID.randomUUID());
                payment.setCreatedAt(now);
                payment.setUpdatedAt(now);

                payment = paymentRepository.saveAndFlush(payment);

                PaymentRefund refund = new PaymentRefund();
                refund.setId(UUID.randomUUID());
                refund.setPaymentId(payment.getId());
                refund.setProviderPaymentId(payment.getProviderPaymentId());
                refund.setReceipt("rx" + UUID.randomUUID().toString()
                                .replace("-", "").substring(0, 30));
                refund.setAmount(new BigDecimal("125.50"));
                refund.setCurrency("INR");
                refund.setStatus(PaymentRefundStatus.REQUESTED);
                refund.setCreatedAt(now);
                refund.setUpdatedAt(now);

                refund = refundRepository.saveAndFlush(refund);

                String providerRefundId = "rfnd_" + UUID.randomUUID().toString().replace("-", "");

                return new Fixture(
                                payment.getId(),
                                refund.getId(),
                                payment.getProviderPaymentId(),
                                providerRefundId);
        }

        private PaymentProviderRefundWebhook webhook(
                        Fixture fixture,
                        String eventId,
                        String status) {

                return new PaymentProviderRefundWebhook(
                                fixture.providerRefundId(),
                                fixture.providerPaymentId(),
                                status,
                                eventId,
                                12550L,
                                "INR",
                                null);
        }

        private void runConcurrently(
                        Runnable first,
                        Runnable second) throws Exception {

                ExecutorService executor = Executors.newFixedThreadPool(2);

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                try {
                        Future<?> firstFuture = executor.submit(() -> {
                                ready.countDown();
                                start.await();
                                first.run();
                                return null;
                        });

                        Future<?> secondFuture = executor.submit(() -> {
                                ready.countDown();
                                start.await();
                                second.run();
                                return null;
                        });

                        assertTrue(ready.await(10, TimeUnit.SECONDS));

                        start.countDown();

                        firstFuture.get(20, TimeUnit.SECONDS);
                        secondFuture.get(20, TimeUnit.SECONDS);

                } finally {
                        executor.shutdownNow();
                }
        }

        private record Fixture(
                        UUID paymentId,
                        UUID refundId,
                        String providerPaymentId,
                        String providerRefundId) {
        }
}