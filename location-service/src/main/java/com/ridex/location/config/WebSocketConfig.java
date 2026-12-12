package com.ridex.location.config;

import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import lombok.RequiredArgsConstructor;

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

        private final StompAuthenticationChannelInterceptor authenticationInterceptor;

        @Value("${ridex.websocket.allowed-origins}")
        private String allowedOrigins;

        @Override
        public void configureMessageBroker(MessageBrokerRegistry registry) {
                registry.enableSimpleBroker("/topic", "/queue");
                registry.setApplicationDestinationPrefixes("/app");
        }

        @Override
        public void registerStompEndpoints(StompEndpointRegistry registry) {

                String[] origins = Arrays.stream(allowedOrigins.split(","))
                                .map(String::trim)
                                .filter(origin -> !origin.isBlank())
                                .toArray(String[]::new);

                if (origins.length == 0) {
                        throw new IllegalStateException(
                                        "At least one WebSocket allowed origin must be configured");
                }

                registry.addEndpoint("/ws/location")
                                .setAllowedOrigins(origins);
        }

        @Override
        public void configureClientInboundChannel(ChannelRegistration registration) {
                registration.interceptors(authenticationInterceptor);
        }
}