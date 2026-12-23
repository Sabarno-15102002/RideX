package com.ridex.payment.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaymentPropertiesTest {

    @Test
    void defaultsToMockProvider() {
        PaymentProperties properties = new PaymentProperties();

        assertEquals("mock", properties.getProvider());
    }

    @Test
    void allowsProviderToBeConfigured() {
        PaymentProperties properties = new PaymentProperties();
        properties.setProvider("custom");

        assertEquals("custom", properties.getProvider());
    }

    @Test
    void razorpayConfigurationHasSafeDefaults() {

        PaymentProperties properties = new PaymentProperties();

        assertNotNull(properties.getRazorpay());
        assertEquals("", properties.getRazorpay().getKeyId());
        assertEquals("", properties.getRazorpay().getKeySecret());
        assertEquals("", properties.getRazorpay().getWebhookSecret());
        assertEquals("INR", properties.getRazorpay().getCurrency());
        assertTrue(properties.getRazorpay().isAutoCapture());
    }

    @Test
    void razorpayConfigurationCanBeUpdated() {

        PaymentProperties properties = new PaymentProperties();

        PaymentProperties.Razorpay razorpay = new PaymentProperties.Razorpay();

        razorpay.setKeyId("rzp_test_example");
        razorpay.setKeySecret("test-secret");
        razorpay.setWebhookSecret("webhook-secret");
        razorpay.setCurrency("INR");
        razorpay.setAutoCapture(false);

        properties.setRazorpay(razorpay);

        assertEquals("rzp_test_example",
                properties.getRazorpay().getKeyId());

        assertEquals("test-secret",
                properties.getRazorpay().getKeySecret());

        assertEquals("webhook-secret",
                properties.getRazorpay().getWebhookSecret());

        assertFalse(properties.getRazorpay().isAutoCapture());
    }

}
