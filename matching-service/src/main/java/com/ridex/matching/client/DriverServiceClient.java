package com.ridex.matching.client;

import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.ridex.matching.dto.request.ReserveDriverRequest;
import com.ridex.matching.dto.response.DriverReservationResponse;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class DriverServiceClient {

        private final LoadBalancerClient loadBalancerClient;
        private final RestClient restClient;
        private final String internalServiceToken;

        public DriverServiceClient(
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
        public boolean reserveDriver(UUID driverId, UUID tripId) {

                ServiceInstance instance = loadBalancerClient.choose("driver-service");

                if (instance == null) {
                        throw new IllegalStateException(
                                        "No available driver-service instance");
                }

                try {
                        DriverReservationResponse response = restClient
                                        .post()
                                        .uri(
                                                        instance.getUri()
                                                                        + "/api/v1/internal/drivers/{driverId}/reservations",
                                                        driverId)
                                        .header(
                                                        "X-Internal-Service-Token",
                                                        internalServiceToken)
                                        .body(new ReserveDriverRequest(tripId))
                                        .retrieve()
                                        .body(DriverReservationResponse.class);

                        log.info(
                                        "Reserve driver response: {}, instance={}",
                                        response,
                                        instance.getInstanceId());

                        return response != null && response.reserved();

                } catch (RestClientException ex) {
                        log.error(
                                        "Driver reservation failed. driverId={}, tripId={}, instance={}, error={}",
                                        driverId,
                                        tripId,
                                        instance.getInstanceId(),
                                        ex.getMessage());

                        throw ex;
                }
        }
}
