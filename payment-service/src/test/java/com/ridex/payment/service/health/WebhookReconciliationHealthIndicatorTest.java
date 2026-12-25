package com.ridex.payment.service.health;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.test.util.ReflectionTestUtils;

import com.ridex.payment.dto.UnmatchedWebhookStatus;
import com.ridex.payment.repository.UnmatchedProviderWebhookRepository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebhookReconciliationHealthIndicatorTest {

    private UnmatchedProviderWebhookRepository repository;
    private WebhookReconciliationHealthIndicator indicator;

    @BeforeEach
    void setUp() {

        repository = mock(UnmatchedProviderWebhookRepository.class);

        indicator = new WebhookReconciliationHealthIndicator(repository);

        ReflectionTestUtils.setField(indicator, "warningThreshold", 50L);
    }

    @Test
    void shouldReturnUpWhenNoUnmatchedWebhooksExist() {

        when(repository.countByStatus(UnmatchedWebhookStatus.PENDING))
                .thenReturn(0L);

        when(repository.countByStatus(UnmatchedWebhookStatus.RETRYING))
                .thenReturn(0L);

        when(repository.countByStatus(UnmatchedWebhookStatus.EXHAUSTED))
                .thenReturn(0L);

        Health health = indicator.health();

        assertEquals(Status.UP, health.getStatus());
    }

    @Test
    void shouldReturnUpWhenUnresolvedCountIsBelowThreshold() {

        when(repository.countByStatus(UnmatchedWebhookStatus.PENDING))
                .thenReturn(10L);

        when(repository.countByStatus(UnmatchedWebhookStatus.RETRYING))
                .thenReturn(5L);

        when(repository.countByStatus(UnmatchedWebhookStatus.EXHAUSTED))
                .thenReturn(0L);

        Health health = indicator.health();

        assertEquals(Status.UP, health.getStatus());
    }

    @Test
    void shouldReturnOutOfServiceWhenWarningThresholdIsReached() {

        when(repository.countByStatus(UnmatchedWebhookStatus.PENDING))
                .thenReturn(50L);

        when(repository.countByStatus(UnmatchedWebhookStatus.RETRYING))
                .thenReturn(0L);

        when(repository.countByStatus(UnmatchedWebhookStatus.EXHAUSTED))
                .thenReturn(0L);

        Health health = indicator.health();

        assertEquals(Status.OUT_OF_SERVICE, health.getStatus());
    }

    @Test
    void shouldReturnOutOfServiceWhenExhaustedWebhookExists() {

        when(repository.countByStatus(UnmatchedWebhookStatus.PENDING))
                .thenReturn(0L);

        when(repository.countByStatus(UnmatchedWebhookStatus.RETRYING))
                .thenReturn(0L);

        when(repository.countByStatus(UnmatchedWebhookStatus.EXHAUSTED))
                .thenReturn(1L);

        Health health = indicator.health();

        assertEquals(Status.OUT_OF_SERVICE, health.getStatus());
    }

    @Test
    void shouldReturnDownWhenRepositoryFails() {

        when(repository.countByStatus(UnmatchedWebhookStatus.PENDING))
                .thenThrow(new RuntimeException("Database unavailable"));

        Health health = indicator.health();

        assertEquals(Status.DOWN, health.getStatus());
    }
}