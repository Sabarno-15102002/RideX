package com.ridex.payment.service.health;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import com.ridex.payment.config.PaymentProperties;

import static org.junit.jupiter.api.Assertions.*;

class PaymentProviderHealthIndicatorTest {

    private PaymentProperties properties;
    private PaymentProviderHealthIndicator indicator;

    @BeforeEach
    void setUp() {

        properties = new PaymentProperties();

        indicator = new PaymentProviderHealthIndicator(properties);
    }

    @Test
    void shouldReturnUpForMockProvider() {

        properties.setProvider("mock");

        Health health = indicator.health();

        assertEquals(Status.UP, health.getStatus());
    }

    @Test
    void shouldReturnUpForValidRazorpayConfiguration() {

        properties.setProvider("razorpay");

        PaymentProperties.Razorpay razorpay = new PaymentProperties.Razorpay();

        razorpay.setKeyId("test-key");
        razorpay.setKeySecret("test-secret");
        razorpay.setWebhookSecret("test-webhook-secret");
        razorpay.setCurrency("INR");

        properties.setRazorpay(razorpay);

        Health health = indicator.health();

        assertEquals(Status.UP, health.getStatus());
    }

    @Test
    void shouldReturnOutOfServiceWhenRazorpayCredentialsAreMissing() {

        properties.setProvider("razorpay");

        properties.setRazorpay(new PaymentProperties.Razorpay());

        Health health = indicator.health();

        assertEquals(Status.OUT_OF_SERVICE, health.getStatus());
    }

    @Test
    void shouldReturnOutOfServiceForUnsupportedProvider() {

        properties.setProvider("unknown");

        Health health = indicator.health();

        assertEquals(Status.OUT_OF_SERVICE, health.getStatus());
    }

    @Test
    void shouldReturnOutOfServiceWhenProviderIsMissing() {

        properties.setProvider("");

        Health health = indicator.health();

        assertEquals(Status.OUT_OF_SERVICE, health.getStatus());
    }
}