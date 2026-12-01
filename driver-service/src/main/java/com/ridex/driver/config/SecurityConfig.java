package com.ridex.driver.config;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

@Configuration
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

        private final JwtAuthenticationFilter jwtAuthenticationFilter;

        private final InternalServiceAuthenticationFilter internalServiceAuthenticationFilter;

        @Bean
        public SecurityFilterChain securityFilterChain(
                        HttpSecurity http) throws Exception {

                return http
                                .csrf(csrf -> csrf.disable())

                                .sessionManagement(session -> session.sessionCreationPolicy(
                                                SessionCreationPolicy.STATELESS))
                                .authorizeHttpRequests(auth -> auth

                                                .requestMatchers(
                                                                "/actuator/health",
                                                                "/actuator/health/**")
                                                .permitAll()

                                                .requestMatchers("/actuator/**")
                                                .hasRole("ADMIN")

                                                .requestMatchers("/api/v1/internal/**")
                                                .hasRole("INTERNAL_SERVICE")

                                                .requestMatchers("/api/v1/drivers/**")
                                                .hasRole("DRIVER")

                                                .requestMatchers("/api/v1/driver-applications/**")
                                                .hasRole("DRIVER_APPLICANT")

                                                .requestMatchers("/api/v1/admin/**")
                                                .hasRole("ADMIN")

                                                .anyRequest()
                                                .authenticated())
                                .exceptionHandling(exceptions -> exceptions
                                                .authenticationEntryPoint(
                                                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                                                .accessDeniedHandler((request, response, exception) -> {
                                                        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                                                }))
                                .addFilterBefore(
                                                jwtAuthenticationFilter,
                                                UsernamePasswordAuthenticationFilter.class)

                                .addFilterBefore(
                                                internalServiceAuthenticationFilter,
                                                JwtAuthenticationFilter.class)

                                .build();
        }

        @Bean
        public ObjectMapper objectMapper() {
                return new ObjectMapper().registerModule(new JavaTimeModule());
        }

        @Bean
        public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(JwtAuthenticationFilter filter) {

                FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);

                registration.setEnabled(false);

                return registration;
        }

        @Bean
        public FilterRegistrationBean<InternalServiceAuthenticationFilter> internalFilterRegistration(
                        InternalServiceAuthenticationFilter filter) {

                FilterRegistrationBean<InternalServiceAuthenticationFilter> registration = new FilterRegistrationBean<>(
                                filter);

                registration.setEnabled(false);

                return registration;
        }
}
