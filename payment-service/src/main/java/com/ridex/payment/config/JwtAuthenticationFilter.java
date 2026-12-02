package com.ridex.payment.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.ridex.payment.dto.AuthenticatedUser;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

        private final SecretKey secretKey;

        public JwtAuthenticationFilter(
                        @Value("${jwt.secret}") String secret) {

                this.secretKey = Keys.hmacShaKeyFor(
                                secret.getBytes(StandardCharsets.UTF_8));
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

                try {
                        String token = header.substring(7);

                        Jws<Claims> parsed = Jwts.parser()
                                        .verifyWith(secretKey)
                                        .build()
                                        .parseSignedClaims(token);

                        if (!"HS256".equals(parsed.getHeader().getAlgorithm())) {
                                throw new IllegalArgumentException(
                                                "Unsupported JWT algorithm");
                        }

                        Claims claims = parsed.getPayload();

                        Date expiration = claims.getExpiration();

                        if (expiration == null ||
                                        !expiration.after(new Date())) {
                                throw new IllegalArgumentException(
                                                "JWT expiration is missing or invalid");
                        }

                        UUID userId = UUID.fromString(claims.getSubject());

                        String role = claims.get("role", String.class);

                        if (!"RIDER".equals(role)) {
                                throw new IllegalArgumentException(
                                                "Role is not permitted for Payment Service");
                        }

                        AuthenticatedUser principal = new AuthenticatedUser(userId, role);

                        var authentication = new UsernamePasswordAuthenticationToken(
                                        principal,
                                        null,
                                        List.of(new SimpleGrantedAuthority("ROLE_RIDER")));

                        SecurityContextHolder.getContext()
                                        .setAuthentication(authentication);

                } catch (Exception ex) {
                        SecurityContextHolder.clearContext();
                }

                filterChain.doFilter(request, response);
        }
}