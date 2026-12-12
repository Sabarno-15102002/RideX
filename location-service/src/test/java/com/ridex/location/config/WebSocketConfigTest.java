package com.ridex.location.config;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;

class WebSocketConfigTest {

    private WebSocketConfig createConfig() {
        return new WebSocketConfig(
                mock(StompAuthenticationChannelInterceptor.class));
    }

    @Test
    void configuresTopicBrokerAndAppPrefix() {
        WebSocketConfig config = createConfig();

        MessageBrokerRegistry registry = mock(MessageBrokerRegistry.class);

        config.configureMessageBroker(registry);

        verify(registry).enableSimpleBroker("/topic", "/queue");
        verify(registry).setApplicationDestinationPrefixes("/app");
    }

    @Test
    void registersLocationEndpointWithAllowedOrigins() {
        WebSocketConfig config = createConfig();

        ReflectionTestUtils.setField(
                config,
                "allowedOrigins",
                "http://localhost:3000,http://localhost:5173");

        StompEndpointRegistry registry = mock(StompEndpointRegistry.class);

        StompWebSocketEndpointRegistration registration = mock(StompWebSocketEndpointRegistration.class);

        when(registry.addEndpoint("/ws/location"))
                .thenReturn(registration);

        config.registerStompEndpoints(registry);

        verify(registry).addEndpoint("/ws/location");

        verify(registration).setAllowedOrigins(
                "http://localhost:3000",
                "http://localhost:5173");
    }

    @Test
    void configuresClientInboundChannelWithAuthenticationInterceptor() {
        StompAuthenticationChannelInterceptor interceptor = mock(StompAuthenticationChannelInterceptor.class);

        WebSocketConfig config = new WebSocketConfig(interceptor);

        ChannelRegistration registration = mock(ChannelRegistration.class);

        config.configureClientInboundChannel(registration);

        verify(registration).interceptors(interceptor);
    }
}