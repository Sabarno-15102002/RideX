// package com.ridex.driver.integration;

// import static org.assertj.core.api.Assertions.assertThat;

// import java.time.Duration;
// import java.time.Instant;
// import java.util.UUID;
// import java.util.concurrent.TimeUnit;
// import java.util.function.BooleanSupplier;

// import com.fasterxml.jackson.databind.ObjectMapper;
// import com.ridex.driver.DriverServiceApplication;
// import com.ridex.driver.entity.Driver;
// import com.ridex.driver.event.UserRegisteredEvent;
// import com.ridex.driver.repository.DriverRepository;
// import com.ridex.driver.repository.ProcessedEventRepository;

// import org.apache.kafka.clients.admin.AdminClient;
// import org.apache.kafka.clients.admin.NewTopic;
// import org.junit.jupiter.api.BeforeEach;
// import org.junit.jupiter.api.Test;
// import org.springframework.beans.factory.annotation.Autowired;
// import org.springframework.beans.factory.annotation.Qualifier;
// import org.springframework.boot.test.context.SpringBootTest;
// import org.springframework.kafka.core.KafkaTemplate;
// import org.springframework.test.context.DynamicPropertyRegistry;
// import org.springframework.test.context.DynamicPropertySource;

// import org.testcontainers.containers.GenericContainer;
// import org.testcontainers.kafka.KafkaContainer;
// import org.testcontainers.utility.DockerImageName;
// import org.testcontainers.containers.PostgreSQLContainer;
// import org.testcontainers.junit.jupiter.Container;
// import org.testcontainers.junit.jupiter.Testcontainers;

// @SpringBootTest(
//         classes = DriverServiceApplication.class,
//         webEnvironment = SpringBootTest.WebEnvironment.MOCK,
//         properties = {
//                 "eureka.client.enabled=false",
//                 "spring.cloud.discovery.enabled=false",
//                 "spring.task.scheduling.enabled=false",
//                 "ridex.kafka.dlt-test.enabled=false"
//         }
// )
// @Testcontainers
// class UserRegisteredKafkaIntegrationTest {

//     private static final String TOPIC = "user.registered";

//     @Container
//     static final PostgreSQLContainer<?> POSTGRES =
//             new PostgreSQLContainer<>("postgres:16-alpine");

//     @Container
//     static final KafkaContainer KAFKA =
//             new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

//     @Container
//     static final GenericContainer<?> REDIS =
//             new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
//                     .withExposedPorts(6379);

//     @DynamicPropertySource
//     static void configureProperties(DynamicPropertyRegistry registry) {
//         registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
//         registry.add("spring.datasource.username", POSTGRES::getUsername);
//         registry.add("spring.datasource.password", POSTGRES::getPassword);
//         registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
//         registry.add("spring.flyway.enabled", () -> true);

//         registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);

//         registry.add("spring.data.redis.host", REDIS::getHost);
//         registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
//     }

//     @Autowired
//     private DriverRepository driverRepository;

//     @Autowired
//     private ProcessedEventRepository processedEventRepository;

//     @Autowired
//     private ObjectMapper objectMapper;

//     @Autowired
//     @Qualifier("outboxKafkaTemplate")
//     private KafkaTemplate<String, String> kafkaTemplate;

//     @BeforeEach
//     void cleanDatabase() throws Exception {
//         processedEventRepository.deleteAllInBatch();
//         driverRepository.deleteAllInBatch();

//         try (AdminClient admin = AdminClient.create(
//                 java.util.Map.of("bootstrap.servers", KAFKA.getBootstrapServers()))) {
//             if (!admin.listTopics().names().get(10, TimeUnit.SECONDS).contains(TOPIC)) {
//                 admin.createTopics(java.util.List.of(new NewTopic(TOPIC, 1, (short) 1)))
//                         .all().get(10, TimeUnit.SECONDS);
//             }
//         }
//     }

//     @Test
//     void driverRegistrationEvent_shouldCreateDriverAndMarkEventProcessed() throws Exception {
//         UUID eventId = UUID.randomUUID();
//         UUID userId = UUID.randomUUID();

//         publish(new UserRegisteredEvent(
//                 eventId, userId, "Integration Driver", "DRIVER", Instant.now()));

//         awaitCondition(() -> driverRepository.existsByUserId(userId)
//                 && processedEventRepository.existsById(eventId));

//         Driver driver = driverRepository.findByUserId(userId).orElseThrow();
//         assertThat(driver.getName()).isEqualTo("Integration Driver");
//         assertThat(driver.getUserId()).isEqualTo(userId);
//         assertThat(processedEventRepository.existsById(eventId)).isTrue();
//     }

//     @Test
//     void riderRegistrationEvent_shouldNotCreateDriverButShouldMarkEventProcessed() throws Exception {
//         UUID eventId = UUID.randomUUID();
//         UUID userId = UUID.randomUUID();

//         publish(new UserRegisteredEvent(
//                 eventId, userId, "Integration Rider", "RIDER", Instant.now()));

//         awaitCondition(() -> processedEventRepository.existsById(eventId));

//         assertThat(driverRepository.existsByUserId(userId)).isFalse();
//         assertThat(processedEventRepository.existsById(eventId)).isTrue();
//     }

//     @Test
//     void duplicateDriverRegistrationEvent_shouldNotCreateDuplicateDriver() throws Exception {
//         UUID eventId = UUID.randomUUID();
//         UUID userId = UUID.randomUUID();
//         UserRegisteredEvent event = new UserRegisteredEvent(
//                 eventId, userId, "Duplicate Test Driver", "DRIVER", Instant.now());

//         publish(event);
//         awaitCondition(() -> processedEventRepository.existsById(eventId)
//                 && driverRepository.existsByUserId(userId));

//         publish(event);
//         Thread.sleep(1_000);

//         assertThat(driverRepository.findAll().stream()
//                 .filter(driver -> driver.getUserId().equals(userId)))
//                 .hasSize(1);
//         assertThat(processedEventRepository.existsById(eventId)).isTrue();
//     }

//     @Test
//     void registrationForExistingDriver_shouldNotCreateAnotherProfile() throws Exception {
//         UUID userId = UUID.randomUUID();
//         UUID eventId = UUID.randomUUID();

//         Driver existing = driverRepository.saveAndFlush(Driver.builder()
//                 .userId(userId)
//                 .name("Existing Driver")
//                 .licenseNumber("LIC-" + UUID.randomUUID())
//                 .build());

//         publish(new UserRegisteredEvent(
//                 eventId, userId, "New Event Name", "DRIVER", Instant.now()));

//         awaitCondition(() -> processedEventRepository.existsById(eventId));

//         assertThat(driverRepository.findByUserId(userId)).isPresent()
//                 .get()
//                 .extracting(Driver::getId)
//                 .isEqualTo(existing.getId());
//         assertThat(driverRepository.findByUserId(userId).orElseThrow().getName())
//                 .isEqualTo("Existing Driver");
//     }

//     private void publish(UserRegisteredEvent event) throws Exception {
//         String payload = objectMapper.writeValueAsString(event);
//         kafkaTemplate.send(TOPIC, event.userId().toString(), payload)
//                 .get(10, TimeUnit.SECONDS);
//     }

//     private void awaitCondition(BooleanSupplier condition) throws InterruptedException {
//         Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
//         while (Instant.now().isBefore(deadline)) {
//             if (condition.getAsBoolean()) {
//                 return;
//             }
//             Thread.sleep(100);
//         }
//         assertThat(condition.getAsBoolean())
//                 .as("Expected Kafka listener to process the event within 15 seconds")
//                 .isTrue();
//     }
// }
