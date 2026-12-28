package com.ridex.trip.config;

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

import com.ridex.trip.event.event.DriverArrivedEvent;
import com.ridex.trip.event.event.DriverMatchRequestedEvent;
import com.ridex.trip.event.event.DriverRideAcceptedEvent;
import com.ridex.trip.event.event.DriverRideExpiredEvent;
import com.ridex.trip.event.event.DriverRideRejectedEvent;
import com.ridex.trip.event.event.DriverTripCancellationRequestedEvent;
import com.ridex.trip.event.event.DriverTripCompletedEvent;
import com.ridex.trip.event.event.DriverTripStartedEvent;
import com.ridex.trip.event.event.PaymentCreatedEvent;
import com.ridex.trip.event.event.PaymentFailedEvent;
import com.ridex.trip.event.event.PaymentRefundedEvent;
import com.ridex.trip.event.event.PaymentSucceededEvent;
import com.ridex.trip.event.event.RiderCreatedEvent;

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
                                "com.ridex.trip.event");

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
        public ConsumerFactory<String, RiderCreatedEvent> riderCreatedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                RiderCreatedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, DriverMatchRequestedEvent> driverMatchRequestedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverMatchRequestedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, DriverRideAcceptedEvent> driverRideAcceptedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverRideAcceptedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, DriverRideRejectedEvent> driverRideRejectedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverRideRejectedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, DriverRideExpiredEvent> driverRideExpiredConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverRideExpiredEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, DriverArrivedEvent> driverArrivedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverArrivedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, DriverTripStartedEvent> driverTripStartedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverTripStartedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, DriverTripCompletedEvent> driverTripCompletedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverTripCompletedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, PaymentSucceededEvent> paymentSucceededConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                PaymentSucceededEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, PaymentFailedEvent> paymentFailedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                PaymentFailedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, PaymentCreatedEvent> paymentCreatedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                PaymentCreatedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, PaymentRefundedEvent> paymentRefundedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                PaymentRefundedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConsumerFactory<String, DriverTripCancellationRequestedEvent> driverTripCancellationRequestedConsumerFactory() {

                Map<String, Object> config = consumerProperties();

                config.put(
                                JsonDeserializer.VALUE_DEFAULT_TYPE,
                                DriverTripCancellationRequestedEvent.class);

                return new DefaultKafkaConsumerFactory<>(config);
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, RiderCreatedEvent> riderCreatedKafkaListenerContainerFactory(
                        ConsumerFactory<String, RiderCreatedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, RiderCreatedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverMatchRequestedEvent> driverMatchRequestedKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverMatchRequestedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverMatchRequestedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);
                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverRideAcceptedEvent> driverRideAcceptedKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverRideAcceptedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverRideAcceptedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverRideRejectedEvent> driverRideRejectedKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverRideRejectedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverRideRejectedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverRideExpiredEvent> driverRideExpiredKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverRideExpiredEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverRideExpiredEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverArrivedEvent> driverArrivedKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverArrivedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverArrivedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverTripStartedEvent> driverTripStartedKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverTripStartedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverTripStartedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverTripCompletedEvent> driverTripCompletedKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverTripCompletedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverTripCompletedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, PaymentSucceededEvent> paymentSuccededKafkaListenerContainerFactory(
                        ConsumerFactory<String, PaymentSucceededEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, PaymentSucceededEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, PaymentFailedEvent> paymentFailedKafkaListenerContainerFactory(
                        ConsumerFactory<String, PaymentFailedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, PaymentFailedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, PaymentRefundedEvent> paymentRefundedKafkaListenerContainerFactory(
                        ConsumerFactory<String, PaymentRefundedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, PaymentRefundedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, PaymentCreatedEvent> paymentCreatedKafkaListenerContainerFactory(
                        ConsumerFactory<String, PaymentCreatedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, PaymentCreatedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, DriverTripCancellationRequestedEvent> driverTripCancellationRequestedKafkaListenerContainerFactory(
                        ConsumerFactory<String, DriverTripCancellationRequestedEvent> consumerFactory,
                        DefaultErrorHandler errorHandler) {

                ConcurrentKafkaListenerContainerFactory<String, DriverTripCancellationRequestedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();

                factory.setConsumerFactory(consumerFactory);
                factory.setCommonErrorHandler(errorHandler);
                enableObservation(factory);

                return factory;
        }

}