package com.ridex.location.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.ridex.location.dto.AuthenticatedUser;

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

        private final SecretKey secretKey;

        public JwtAuthenticationFilter(
                        @Value("${jwt.secret}") String secret) {
                this.secretKey = Keys.hmacShaKeyFor(
                                secret.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        protected void doFilterInternal(
                        HttpServletRequest request,
                        HttpServletResponse response,
                        FilterChain filterChain) throws ServletException, IOException {

                String header = request.getHeader("Authorization");

                if (header == null ||
                                !header.startsWith("Bearer ")) {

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

                        UUID userId = UUID.fromString(claims.getSubject());

                        String role = claims.get("role", String.class);

                        AuthenticatedUser principal = new AuthenticatedUser(
                                        userId,
                                        role);

                        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                                        principal,
                                        null,
                                        List.of(
                                                        new SimpleGrantedAuthority(
                                                                        "ROLE_" + role)));

                        SecurityContextHolder
                                        .getContext()
                                        .setAuthentication(authentication);

                } catch (Exception ex) {
                        SecurityContextHolder.clearContext();

                        log.warn(
                                        "JWT authentication failed for {}: {}",
                                        request.getRequestURI(),
                                        ex.getMessage());
                }

                filterChain.doFilter(request, response);
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
                return request.getRequestURI()
                                .startsWith("/api/v1/internal/");
        }
}