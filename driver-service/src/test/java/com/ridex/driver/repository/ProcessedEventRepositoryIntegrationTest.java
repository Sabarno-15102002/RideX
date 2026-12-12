package com.ridex.driver.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ProcessedEventRepositoryIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired
    private ProcessedEventRepository repository;

    @Test
    void claimEvent_shouldInsertNewEvent() {
        UUID eventId = UUID.randomUUID();

        int result = repository.claimEvent(eventId);

        assertThat(result).isEqualTo(1);
        assertThat(repository.existsById(eventId)).isTrue();
    }

    @Test
    void claimEvent_shouldIgnoreDuplicateEvent() {
        UUID eventId = UUID.randomUUID();

        int first = repository.claimEvent(eventId);
        int second = repository.claimEvent(eventId);

        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();

        assertThat(repository.count()).isEqualTo(1);
    }
}