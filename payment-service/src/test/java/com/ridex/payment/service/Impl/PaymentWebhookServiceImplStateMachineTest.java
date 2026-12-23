package com.ridex.payment.service.Impl;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.ridex.payment.config.PaymentMetrics;
import com.ridex.payment.dto.PaymentAttemptStatus;
import com.ridex.payment.exception.IllegalOperationException;
import com.ridex.payment.repository.PaymentAttemptRepository;
import com.ridex.payment.repository.PaymentProviderEventRepository;
import com.ridex.payment.repository.PaymentRepository;
import com.ridex.payment.service.util.OutboxEventService;

class PaymentWebhookServiceImplStateMachineTest {

    private PaymentWebhookServiceImpl service;

    @BeforeEach
    void setUp() {

        service = new PaymentWebhookServiceImpl(
                org.mockito.Mockito.mock(
                        PaymentProviderEventRepository.class),
                org.mockito.Mockito.mock(
                        PaymentRepository.class),
                org.mockito.Mockito.mock(
                        PaymentAttemptRepository.class),
                org.mockito.Mockito.mock(
                        OutboxEventService.class),
                org.mockito.Mockito.mock(
                        PaymentMetrics.class));
    }

    @Test
    void mapsProviderSuccess() {

        assertEquals(
                PaymentAttemptStatus.SUCCESS,
                ReflectionTestUtils.invokeMethod(
                        service,
                        "mapAttemptStatus",
                        "SUCCESS"));
    }

    @Test
    void mapsProviderFailure() {

        assertEquals(
                PaymentAttemptStatus.FAILED,
                ReflectionTestUtils.invokeMethod(
                        service,
                        "mapAttemptStatus",
                        "FAILED"));
    }

    @Test
    void rejectsUnsupportedProviderStatus() {

        assertThrows(
                IllegalOperationException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        service,
                        "mapAttemptStatus",
                        "PROCESSING"));
    }

    @Test
    void processingAttemptCanBecomeSuccessOrFailed() {

        assertTrue(transition(
                PaymentAttemptStatus.PROCESSING,
                PaymentAttemptStatus.SUCCESS));

        assertTrue(transition(
                PaymentAttemptStatus.PROCESSING,
                PaymentAttemptStatus.FAILED));
    }

    @Test
    void failedAttemptCanBecomeSuccessForLateCapture() {

        assertTrue(transition(
                PaymentAttemptStatus.FAILED,
                PaymentAttemptStatus.SUCCESS));
    }

    @Test
    void successfulAttemptCannotBeDowngradedByLateFailure() {

        assertFalse(transition(
                PaymentAttemptStatus.SUCCESS,
                PaymentAttemptStatus.FAILED));
    }

    @Test
    void failedAttemptDoesNotApplyAnotherFailure() {

        assertFalse(transition(
                PaymentAttemptStatus.FAILED,
                PaymentAttemptStatus.FAILED));
    }

    private boolean transition(
            PaymentAttemptStatus current,
            PaymentAttemptStatus target) {

        return ReflectionTestUtils.invokeMethod(
                service,
                "shouldApplyAttemptTransition",
                current,
                target);
    }
}