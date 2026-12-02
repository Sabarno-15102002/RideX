
package com.ridex.payment.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ridex.pricing")
public record PricingProperties(
        String baseUrl,
        Timeout timeout,
        Retry retry
) {

    public PricingProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "http://localhost:8087";
        }

        if (timeout == null) {
            timeout = new Timeout(
                    Duration.ofSeconds(2),
                    Duration.ofSeconds(3)
            );
        }

        if (retry == null) {
            retry = new Retry(
                    3,
                    Duration.ofMillis(500),
                    2.0
            );
        }
    }

    public record Timeout(
            Duration connect,
            Duration read
    ) {
        public Timeout {
            if (connect == null) {
                connect = Duration.ofSeconds(2);
            }

            if (read == null) {
                read = Duration.ofSeconds(3);
            }
        }
    }

    public record Retry(
            int maxAttempts,
            Duration waitDuration,
            double exponentialBackoffMultiplier
    ) {
        public Retry {
            if (maxAttempts <= 0) {
                maxAttempts = 3;
            }

            if (waitDuration == null) {
                waitDuration = Duration.ofMillis(500);
            }

            if (exponentialBackoffMultiplier <= 0) {
                exponentialBackoffMultiplier = 2.0;
            }
        }
    }
}
