package com.ridex.driver.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.ridex.driver.dto.AuthenticatedUser;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

        private static final Set<String> ALLOWED_ROLES = Set.of(
                        "DRIVER",
                        "DRIVER_APPLICANT",
                        "ADMIN");

        private final SecretKey secretKey;

        public JwtAuthenticationFilter(
                        @Value("${jwt.secret}") String secret) {

                byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);

                if (keyBytes.length < 32) {
                        throw new IllegalStateException(
                                        "JWT secret must contain at least 32 bytes for HS256");
                }

                this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
                return request.getRequestURI()
                                .startsWith("/api/v1/internal/");
        }

        @Override
        protected void doFilterInternal(
                        HttpServletRequest request,
                        HttpServletResponse response,
                        FilterChain filterChain) throws ServletException, IOException {

                String header = request.getHeader("Authorization");

                if (header == null || !header.startsWith("Bearer ")) {
                        filterChain.doFilter(request, response);
                        return;
                }

                String token = header.substring(7);

                try {
                        Claims claims = Jwts.parser()
                                        .verifyWith(secretKey)
                                        .build()
                                        .parseSignedClaims(token)
                                        .getPayload();

                        if (claims.getExpiration() == null ||
                                        !claims.getExpiration().toInstant()
                                                        .isAfter(Instant.now())) {
                                throw new IllegalArgumentException(
                                                "JWT expiration is missing or invalid");
                        }

                        UUID userId = UUID.fromString(claims.getSubject());

                        String role = claims.get("role", String.class);

                        if (role == null || !ALLOWED_ROLES.contains(role)) {
                                throw new IllegalArgumentException(
                                                "Unsupported JWT role");
                        }

                        AuthenticatedUser principal = new AuthenticatedUser(userId, role);

                        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                                        principal,
                                        null,
                                        List.of(
                                                        new SimpleGrantedAuthority(
                                                                        "ROLE_" + role)));

                        SecurityContextHolder.getContext()
                                        .setAuthentication(authentication);

                } catch (Exception exception) {

                        SecurityContextHolder.clearContext();
                }

                filterChain.doFilter(request, response);
        }
}
