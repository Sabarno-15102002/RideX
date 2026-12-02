package com.ridex.payment.config;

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
public class InternalServiceAuthenticationFilter extends OncePerRequestFilter {

    private static final String INTERNAL_PATH = "/api/v1/internal/";
    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Service-Token";

    private final byte[] configuredToken;

    public InternalServiceAuthenticationFilter(
            @Value("${security.internal-service.token}") String token) {

        if (token == null || token.isBlank()) {
            throw new IllegalStateException(
                    "INTERNAL_SERVICE_TOKEN must be configured");
        }

        this.configuredToken = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(INTERNAL_PATH);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String suppliedToken = request.getHeader(INTERNAL_TOKEN_HEADER);

        if (suppliedToken == null || suppliedToken.isBlank()) {
            reject(response);
            return;
        }

        byte[] suppliedBytes = suppliedToken.getBytes(StandardCharsets.UTF_8);

        if (!MessageDigest.isEqual(configuredToken, suppliedBytes)) {
            reject(response);
            return;
        }

        var authentication = new UsernamePasswordAuthenticationToken(
                "internal-service",
                null,
                List.of(new SimpleGrantedAuthority(
                        "ROLE_INTERNAL_SERVICE")));

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);

        filterChain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response) throws IOException {
        SecurityContextHolder.clearContext();

        response.sendError(
                HttpServletResponse.SC_UNAUTHORIZED,
                "Invalid internal service credentials");
    }
}
