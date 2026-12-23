package com.ridex.payment.repository;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class UnmatchedProviderWebhookRepositoryIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {

        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private UnmatchedProviderWebhookRepository repository;

    @Test
    void insertsUnmatchedWebhook() {

        Instant now = Instant.now();

        int inserted = repository.insertIfAbsent(
                UUID.randomUUID(),
                "razorpay",
                "evt-quarantine-1",
                "refund.processed",
                "pay_unknown",
                "rfnd_123",
                "PROCESSED",
                12550L,
                "INR",
                "Refund not found",
                "{\"event\":\"refund.processed\"}",
                now);

        assertEquals(1, inserted);

        var stored = repository.findByProviderAndEventId(
                "razorpay",
                "evt-quarantine-1");

        assertTrue(stored.isPresent());
        assertEquals("pay_unknown", stored.get().getProviderPaymentId());
        assertEquals("rfnd_123", stored.get().getProviderRefundId());
        assertEquals("PROCESSED", stored.get().getRefundStatus());
        assertEquals("INR", stored.get().getCurrency());
        assertEquals(0, stored.get().getRetryCount());
    }

    @Test
    void duplicateQuarantineEventIsNotInsertedTwice() {

        Instant now = Instant.now();

        int first = repository.insertIfAbsent(
                UUID.randomUUID(),
                "razorpay",
                "evt-quarantine-2",
                "refund.failed",
                "pay_unknown",
                "rfnd_456",
                "FAILED",
                12550L,
                "INR",
                "Refund not found",
                "{\"event\":\"refund.failed\"}",
                now);

        int second = repository.insertIfAbsent(
                UUID.randomUUID(),
                "razorpay",
                "evt-quarantine-2",
                "refund.failed",
                "pay_unknown",
                "rfnd_456",
                "FAILED",
                12550L,
                "INR",
                "Refund not found",
                "{\"event\":\"refund.failed\"}",
                now);

        assertEquals(1, first);
        assertEquals(0, second);

        assertEquals(
                1,
                repository.findAll().stream()
                        .filter(event -> event.getEventId()
                                .equals("evt-quarantine-2"))
                        .count());
    }
}