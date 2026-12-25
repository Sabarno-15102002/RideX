package com.ridex.payment.service.health;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.admin.AdminClient;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

@Component("kafka")
@RequiredArgsConstructor
public class KafkaHealthIndicator implements HealthIndicator {

    private final AdminClient adminClient;

    @Override
    public Health health() {

        try {
            int brokerCount = adminClient
                    .describeCluster()
                    .nodes()
                    .get(3, TimeUnit.SECONDS)
                    .size();

            if (brokerCount == 0) {
                return Health.down()
                        .withDetail("reason", "no-kafka-brokers-available")
                        .build();
            }

            return Health.up()
                    .withDetail("brokerCount", brokerCount)
                    .build();

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            return Health.down()
                    .withDetail("reason", "kafka-health-check-interrupted")
                    .build();

        } catch (TimeoutException exception) {

            return Health.down()
                    .withDetail("reason", "kafka-health-check-timeout")
                    .build();

        } catch (Exception exception) {

            return Health.down()
                    .withDetail("reason", "kafka-unreachable")
                    .build();
        }
    }
}