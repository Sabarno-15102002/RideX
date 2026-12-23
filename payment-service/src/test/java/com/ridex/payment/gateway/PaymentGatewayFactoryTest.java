
package com.ridex.payment.gateway;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;

import com.ridex.payment.config.PaymentProperties;
import com.ridex.payment.exception.IllegalOperationException;

class PaymentGatewayFactoryTest {

    @Test
    void returnsMockGatewayByDefault() {

        PaymentProperties properties = new PaymentProperties();

        MockPaymentGateway mockGateway = new MockPaymentGateway();
        RazorpayPaymentGateway razorpayGateway = mock(RazorpayPaymentGateway.class);

        PaymentGatewayFactory factory = new PaymentGatewayFactory(
                properties,
                mockGateway,
                razorpayGateway);

        assertSame(mockGateway, factory.getGateway());
    }

    @Test
    void returnsRazorpayGatewayWhenConfigured() {

        PaymentProperties properties = new PaymentProperties();
        properties.setProvider("razorpay");

        MockPaymentGateway mockGateway = new MockPaymentGateway();
        RazorpayPaymentGateway razorpayGateway = mock(RazorpayPaymentGateway.class);

        PaymentGatewayFactory factory = new PaymentGatewayFactory(
                properties,
                mockGateway,
                razorpayGateway);

        assertSame(razorpayGateway, factory.getGateway());
    }

    @Test
    void rejectsUnsupportedProvider() {

        PaymentProperties properties = new PaymentProperties();
        properties.setProvider("unsupported");

        PaymentGatewayFactory factory = new PaymentGatewayFactory(
                properties,
                new MockPaymentGateway(),
                mock(RazorpayPaymentGateway.class));

        assertThrows(
                IllegalOperationException.class,
                factory::getGateway);
    }
}
