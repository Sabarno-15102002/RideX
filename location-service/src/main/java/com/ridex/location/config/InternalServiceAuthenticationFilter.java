package com.ridex.location.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class InternalServiceAuthenticationFilter
                extends OncePerRequestFilter {

        private static final String INTERNAL_HEADER = "X-Internal-Service-Token";

        private final byte[] expectedToken;

        public InternalServiceAuthenticationFilter(
                        @Value("${security.internal-service.token}") String token) {

                if (token == null || token.length() < 32) {
                        throw new IllegalStateException(
                                        "INTERNAL_SERVICE_TOKEN must be at least 32 characters");
                }

                this.expectedToken = token.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
                return !request.getRequestURI()
                                .startsWith("/api/v1/internal/");
        }

        @Override
        protected void doFilterInternal(
                        HttpServletRequest request,
                        HttpServletResponse response,
                        FilterChain filterChain) throws ServletException, IOException {

                String suppliedToken = request.getHeader(INTERNAL_HEADER);

                if (suppliedToken == null ||
                                !MessageDigest.isEqual(
                                                expectedToken,
                                                suppliedToken.getBytes(StandardCharsets.UTF_8))) {

                        response.sendError(
                                        HttpServletResponse.SC_UNAUTHORIZED,
                                        "Internal service authentication required");

                        return;
                }

                var authentication = new UsernamePasswordAuthenticationToken(
                                "ridex-internal-service",
                                null,
                                List.of(
                                                new SimpleGrantedAuthority(
                                                                "ROLE_INTERNAL_SERVICE")));

                SecurityContextHolder.getContext()
                                .setAuthentication(authentication);

                filterChain.doFilter(request, response);
        }
}