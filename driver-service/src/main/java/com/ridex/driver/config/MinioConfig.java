package com.ridex.driver.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.minio.MinioClient;

@Configuration
public class MinioConfig {

    @Bean(name = "internalMinioClient")
    public MinioClient internalMinioClient(
            @Value("${storage.minio.endpoint}") String endpoint,
            @Value("${storage.minio.access-key}") String accessKey,
            @Value("${storage.minio.secret-key}") String secretKey,
        @Value("${storage.minio.region:us-east-1}") String region) {

        return buildClient(endpoint, accessKey, secretKey, region);
    }

    @Bean(name = "publicMinioClient")
    public MinioClient publicMinioClient(
            @Value("${storage.minio.public-endpoint}") String endpoint,
            @Value("${storage.minio.access-key}") String accessKey,
            @Value("${storage.minio.secret-key}") String secretKey,
            @Value("${storage.minio.region:us-east-1}") String region) {

        return buildClient(endpoint, accessKey, secretKey, region);
    }

    private MinioClient buildClient(
            String endpoint,
            String accessKey,
            String secretKey,
            String region) {

        if (endpoint == null || endpoint.isBlank()
                || accessKey == null || accessKey.isBlank()
                || secretKey == null || secretKey.isBlank()) {

            throw new IllegalStateException(
                    "MinIO configuration is incomplete");
        }

        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .region(region)
                .build();
    }

}
