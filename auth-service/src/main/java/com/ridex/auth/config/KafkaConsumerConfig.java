package com.ridex.auth.config;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;

import com.ridex.auth.event.DriverApplicationApprovedEvent;

@Configuration
public class KafkaConsumerConfig {

        @Value("${spring.kafka.bootstrap-servers}")
        private String bootstrapServers;

        private Map<String, Object> consumerProperties() {

                Map<String, Object> config = new HashMap<>();

                config.put(
                                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                                bootstrapServers);

                config.put(
                                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,
                                ErrorHandlingDeserializer.class);

                config.put(
                                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,
                                ErrorHandlingDeserializer.class);

                config.put(
                                ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS,
                                StringDeserializer.class);
                config.put(
                                ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS,
                                JsonDeserializer.class);

                config.put(
                                JsonDeserializer.TRUSTED_PACKAGES,
                                "com.ridex.driver.event");

                config.put(
                                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG,
                                false);

                config.put(
                                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                                "earliest");

                return config;
        }

        private <K, V> void enableObservation(ConcurrentKafkaListenerContainerFactory<K, V> factory) {

                factory.getContainerProperties().setObservationEnabled(true);
        }

        @Bean
        public ConsumerFactory<String, DriverApplicationApprovedEvent> driverApplicationApprovedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverApplicationApprovedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverApplicationApprovedEvent> driverApplicationApprovedKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverApplicationApprovedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverApplicationApprovedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConsumerFactory<String, String> dltTestConsumerFactory() {

                Map<String, Object> config = new HashMap<>();

                config.put(
                        ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                        bootstrapServers
                );

                config.put(
                        ConsumerConfig.GROUP_ID_CONFIG,
                        "ridex-dlt-test-group"
                );

                config.put(
                        ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,
                        StringDeserializer.class
                );

                config.put(
                        ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,
                        StringDeserializer.class
                );

                config.put(
                        ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG,
                        false
                );

                config.put(
                        ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                        "earliest"
                );

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, String>
                dltTestKafkaListenerContainerFactory(
                        ConsumerFactory<String, String> dltTestConsumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, String> factory =
                        new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(dltTestConsumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }
}