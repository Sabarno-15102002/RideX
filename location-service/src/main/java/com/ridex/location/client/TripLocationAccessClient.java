package com.ridex.location.client;

import java.net.URI;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

@Component
public class TripLocationAccessClient {

    private final RestClient restClient;
    private final String internalToken;

    public TripLocationAccessClient(
            @Value("${ridex.services.trip.base-url}") String tripServiceUrl,
            @Value("${security.internal-service.token}") String internalToken) {

        this.restClient = RestClient.builder()
                .baseUrl(tripServiceUrl)
                .build();

        this.internalToken = internalToken;
    }

    public boolean canRiderAccessLocation(
            UUID tripId,
            UUID riderUserId,
            UUID driverId) {

        try {
            restClient.get()
                    .uri(uriBuilder -> buildUri(
                            uriBuilder,
                            tripId,
                            riderUserId,
                            driverId))
                    .header("X-Internal-Service-Token", internalToken)
                    .retrieve()
                    .toBodilessEntity();

            return true;

        } catch (HttpClientErrorException ex) {
            return false;
        }
    }

    private URI buildUri(
            UriBuilder uriBuilder,
            UUID tripId,
            UUID riderUserId,
            UUID driverId) {

        return uriBuilder
                .path("/api/v1/internal/trips/{tripId}/location-access")
                .queryParam("riderUserId", riderUserId)
                .queryParam("driverId", driverId)
                .build(tripId);
    }
}