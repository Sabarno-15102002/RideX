package com.ridex.payment.client;

import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.ridex.payment.dto.response.FareQuoteResponse;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class PricingServiceClient {

    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Service-Token";

    private final LoadBalancerClient loadBalancerClient;
    private final RestClient restClient;
    private final String internalServiceToken;

    public PricingServiceClient(
            LoadBalancerClient loadBalancerClient,
            RestClient.Builder restClientBuilder,
            @Value("${security.internal-service.token}") String internalServiceToken) {

        this.loadBalancerClient = loadBalancerClient;
        this.internalServiceToken = internalServiceToken;

        if (internalServiceToken == null ||
                internalServiceToken.isBlank()) {
            throw new IllegalStateException(
                    "INTERNAL_SERVICE_TOKEN must be configured");
        }

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory();

        requestFactory.setReadTimeout(Duration.ofSeconds(2));

        this.restClient = restClientBuilder
                .requestFactory(requestFactory)
                .build();
    }

    @Retryable(retryFor = {
            ResourceAccessException.class,
            HttpServerErrorException.class
    }, maxAttempts = 2, backoff = @Backoff(delay = 100))
    public FareQuoteResponse getFareQuote(UUID tripId) {

        ServiceInstance instance = loadBalancerClient.choose("pricing-service");

        if (instance == null) {
            throw new IllegalStateException(
                    "No available pricing-service instance");
        }

        try {
            return restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .scheme(instance.getUri().getScheme())
                            .host(instance.getHost())
                            .port(instance.getPort())
                            .path(
                                    "/api/v1/internal/pricing/trips/{tripId}")
                            .build(tripId))
                    .header(
                            INTERNAL_TOKEN_HEADER,
                            internalServiceToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });

        } catch (RestClientException ex) {
            log.error(
                    "Error while calling Pricing Service: {}",
                    ex.getMessage());
            throw ex;
        }
    }
}
