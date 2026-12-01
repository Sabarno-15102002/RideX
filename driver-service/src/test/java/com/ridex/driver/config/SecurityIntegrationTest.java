
package com.ridex.driver.config;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import com.ridex.driver.controller.DriverController;
import com.ridex.driver.controller.DriverReservationController;
import com.ridex.driver.service.DriverReservationService;
import com.ridex.driver.service.DriverService;
import com.ridex.driver.service.DriverTripService;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {
                DriverController.class,
                DriverReservationController.class
}, properties = {
                "jwt.secret=driver-service-integration-test-secret-key-at-least-32-bytes",
                "security.internal-service.token=driver-service-internal-test-token-at-least-32-bytes"
})
@Import({
                SecurityConfig.class,
                JwtAuthenticationFilter.class,
                InternalServiceAuthenticationFilter.class
})
class SecurityIntegrationTest {

        private static final String SECRET = "driver-service-integration-test-secret-key-at-least-32-bytes";

        private static final String INTERNAL_TOKEN = "driver-service-internal-test-token-at-least-32-bytes";

        private static final SecretKey SECRET_KEY = Keys.hmacShaKeyFor(
                        SECRET.getBytes(StandardCharsets.UTF_8));

        @Autowired
        private MockMvc mockMvc;

        @MockitoBean
        private DriverService driverService;

        @MockitoBean
        private DriverTripService driverTripService;

        @MockitoBean
        private DriverReservationService driverReservationService;

        @Test
        void protectedEndpoint_withoutToken_shouldReturnUnauthorized()
                        throws Exception {

                UUID tripId = UUID.randomUUID();

                mockMvc.perform(post(
                                "/api/v1/drivers/me/trips/{tripId}/accept",
                                tripId))
                                .andExpect(status().isUnauthorized());

                verifyNoInteractions(driverTripService);
        }

        @Test
        void protectedEndpoint_withInvalidToken_shouldReturnUnauthorized()
                        throws Exception {

                UUID tripId = UUID.randomUUID();

                mockMvc.perform(post(
                                "/api/v1/drivers/me/trips/{tripId}/accept",
                                tripId).header(
                                                "Authorization",
                                                "Bearer invalid-token"))
                                .andExpect(status().isUnauthorized());

                verifyNoInteractions(driverTripService);
        }

        @Test
        void driverEndpoint_withDriverRole_shouldAllowAccess()
                        throws Exception {

                UUID userId = UUID.randomUUID();
                UUID tripId = UUID.randomUUID();

                String token = createToken(userId, "DRIVER");

                mockMvc.perform(post(
                                "/api/v1/drivers/me/trips/{tripId}/accept",
                                tripId).header(
                                                "Authorization",
                                                "Bearer " + token))
                                .andExpect(status().isNoContent());

                verify(driverTripService).acceptTrip(userId, tripId);
        }

        @Test
        void driverEndpoint_withDriverApplicantRole_shouldForbidAccess()
                        throws Exception {

                UUID userId = UUID.randomUUID();
                UUID tripId = UUID.randomUUID();

                String token = createToken(userId, "DRIVER_APPLICANT");

                mockMvc.perform(post(
                                "/api/v1/drivers/me/trips/{tripId}/accept",
                                tripId).header(
                                                "Authorization",
                                                "Bearer " + token))
                                .andExpect(status().isForbidden());

                verifyNoInteractions(driverTripService);
        }

        @Test
        void internalReservationEndpoint_withoutServiceToken_shouldReject()
                        throws Exception {

                UUID driverId = UUID.randomUUID();
                UUID tripId = UUID.randomUUID();

                mockMvc.perform(post(
                                "/api/v1/internal/drivers/{driverId}/reservations",
                                driverId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {
                                                    "tripId": "%s"
                                                }
                                                """.formatted(tripId)))
                                .andExpect(status().isUnauthorized());

                verifyNoInteractions(driverReservationService);
        }

        @Test
        void internalReservationEndpoint_withServiceToken_shouldAllow()
                        throws Exception {

                UUID driverId = UUID.randomUUID();
                UUID tripId = UUID.randomUUID();

                when(driverReservationService.reserveDriver(driverId, tripId))
                                .thenReturn(true);

                mockMvc.perform(post(
                                "/api/v1/internal/drivers/{driverId}/reservations",
                                driverId)
                                .header(
                                                "X-Internal-Service-Token",
                                                INTERNAL_TOKEN)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {
                                                    "tripId": "%s"
                                                }
                                                """.formatted(tripId)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.reserved").value(true));

                verify(driverReservationService)
                                .reserveDriver(driverId, tripId);
        }

        private String createToken(UUID userId, String role) {

                Instant now = Instant.now();

                return Jwts.builder()
                                .subject(userId.toString())
                                .claim("role", role)
                                .issuedAt(Date.from(now))
                                .expiration(Date.from(now.plusSeconds(900)))
                                .signWith(SECRET_KEY)
                                .compact();
        }
}
