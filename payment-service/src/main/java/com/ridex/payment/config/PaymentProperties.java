
package com.ridex.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

@ConfigurationProperties(prefix = "ridex.payment")
@Getter
@Setter
public class PaymentProperties {

    private String provider = "mock";

    private Razorpay razorpay = new Razorpay();

    @Getter
    @Setter
    public static class Razorpay {

        private String keyId = "";

        private String keySecret = "";

        private String webhookSecret = "";

        private String currency = "INR";

        private boolean autoCapture = true;
    }
}
