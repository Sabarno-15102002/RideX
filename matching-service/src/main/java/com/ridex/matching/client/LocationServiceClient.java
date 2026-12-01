package com.ridex.matching.client;

import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.ridex.matching.dto.response.NearbyDriverResponse;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class LocationServiceClient {

        private final LoadBalancerClient loadBalancerClient;
        private final RestClient restClient;
        private final String internalServiceToken;

        public LocationServiceClient(
                        LoadBalancerClient loadBalancerClient,
                        RestClient.Builder restClientBuilder,
                        @Value("${security.internal-service.token}") String internalServiceToken) {

                this.loadBalancerClient = loadBalancerClient;
                this.internalServiceToken = internalServiceToken;

                JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory();

                requestFactory.setReadTimeout(Duration.ofSeconds(2));

                this.restClient = restClientBuilder
                                .requestFactory(requestFactory)
                                .build();
        }

        @Retryable(retryFor = RestClientException.class, maxAttempts = 2, backoff = @Backoff(delay = 100))
        public List<NearbyDriverResponse> findNearbyDrivers(
                        double latitude,
                        double longitude,
                        double radiusKm) {

                ServiceInstance instance = loadBalancerClient.choose("location-service");

                if (instance == null) {
                        throw new IllegalStateException(
                                        "No available location-service instance");
                }

                try {
                        List<NearbyDriverResponse> response = restClient.get()
                                        .uri(uriBuilder -> uriBuilder
                                                        .scheme(instance.getUri().getScheme())
                                                        .host(instance.getHost())
                                                        .port(instance.getPort())
                                                        .path("/api/v1/internal/drivers/nearby")
                                                        .queryParam("latitude", latitude)
                                                        .queryParam("longitude", longitude)
                                                        .queryParam("radiusKm", radiusKm)
                                                        .build())
                                        .header(
                                                        "X-Internal-Service-Token",
                                                        internalServiceToken)
                                        .retrieve()
                                        .body(new ParameterizedTypeReference<>() {
                                        });

                        log.info(
                                        "Nearby drivers response: {}, instance={}",
                                        response,
                                        instance.getInstanceId());

                        return response == null ? List.of() : response;

                } catch (RestClientException ex) {
                        log.error(
                                        "Location service call failed. instance={}",
                                        instance.getInstanceId(),
                                        ex);

                        throw ex;
                }
        }

}