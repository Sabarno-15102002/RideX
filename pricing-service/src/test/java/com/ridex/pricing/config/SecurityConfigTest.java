package com.ridex.pricing.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@WebMvcTest(controllers = TestSecurityController.class)
@Import({
                SecurityConfig.class,
                JwtAuthenticationFilter.class,
                InternalServiceAuthenticationFilter.class
})
@TestPropertySource(properties = {
                "jwt.secret=01234567890123456789012345678901",
                "security.internal-service.token=test-internal-service-token"
})
class SecurityConfigTest {

        private static final String JWT_SECRET = "01234567890123456789012345678901";

        private static final String INTERNAL_TOKEN = "test-internal-service-token";

        @Autowired
        private MockMvc mockMvc;

        private String generateToken(String role) {

                SecretKey secretKey = Keys.hmacShaKeyFor(
                                JWT_SECRET.getBytes(StandardCharsets.UTF_8));

                long now = System.currentTimeMillis();

                return Jwts.builder()
                                .subject(UUID.randomUUID().toString())
                                .claim("role", role)
                                .issuedAt(new Date(now))
                                .expiration(new Date(now + 60_000))
                                .signWith(secretKey)
                                .compact();
        }

        // --------------------------------------------------
        // Public Pricing API
        // --------------------------------------------------

        @Test
        void shouldRejectUnauthenticatedPricingRequest() throws Exception {

                mockMvc.perform(get("/api/v1/pricing/test"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void shouldAllowRiderToAccessPricingEndpoint() throws Exception {

                String token = generateToken("RIDER");

                mockMvc.perform(get("/api/v1/pricing/test")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk());
        }

        @Test
        void shouldRejectDriverAccessToPricingEndpoint() throws Exception {

                String token = generateToken("DRIVER");

                mockMvc.perform(get("/api/v1/pricing/test")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isForbidden());
        }

        // --------------------------------------------------
        // Internal Pricing API
        // --------------------------------------------------

        @Test
        void shouldRejectInternalRequestWithoutToken() throws Exception {

                mockMvc.perform(get("/api/v1/internal/test"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void shouldRejectInternalRequestWithInvalidToken() throws Exception {

                mockMvc.perform(get("/api/v1/internal/test")
                                .header(
                                                "X-Internal-Service-Token",
                                                "invalid-token"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void shouldAllowInternalRequestWithValidToken() throws Exception {

                mockMvc.perform(get("/api/v1/internal/test")
                                .header(
                                                "X-Internal-Service-Token",
                                                INTERNAL_TOKEN))
                                .andExpect(status().isOk());
        }

        @Test
        void shouldNotAllowRiderJwtToAccessInternalEndpoint() throws Exception {

                String token = generateToken("RIDER");

                mockMvc.perform(get("/api/v1/internal/test")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isUnauthorized());
        }

        // --------------------------------------------------
        // Other protected endpoints
        // --------------------------------------------------

        @Test
        void shouldRejectUnauthenticatedOtherProtectedEndpoint()
                        throws Exception {

                mockMvc.perform(get("/test/protected"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void shouldAllowAuthenticatedUserOnOtherProtectedEndpoint()
                        throws Exception {

                String token = generateToken("RIDER");

                mockMvc.perform(get("/test/protected")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk());
        }

        // --------------------------------------------------
        // Actuator
        // --------------------------------------------------

        @Test
        void shouldPermitActuatorEndpoint() throws Exception {

                mockMvc.perform(get("/actuator/test"))
                                .andExpect(status().isOk());
        }
}
