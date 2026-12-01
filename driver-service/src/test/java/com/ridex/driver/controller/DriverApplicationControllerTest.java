package com.ridex.driver.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.ridex.driver.dto.AuthenticatedUser;
import com.ridex.driver.dto.request.DriverApplicationRequest;
import com.ridex.driver.dto.response.DriverApplicationDocumentResponse;
import com.ridex.driver.dto.response.DriverApplicationResponse;
import com.ridex.driver.service.DriverApplicationService;
import com.ridex.driver.utilities.DocumentVerificationStatus;
import com.ridex.driver.utilities.DriverApplicationStatus;
import com.ridex.driver.utilities.DriverDocumentType;
import com.ridex.driver.utilities.VehicleType;

@ExtendWith(MockitoExtension.class)
class DriverApplicationControllerTest {

        @Mock
        private DriverApplicationService applicationService;

        @InjectMocks
        private DriverApplicationController controller;

        private UUID userId;

        @BeforeEach
        void setUp() {

                userId = UUID.randomUUID();

                var authentication = new UsernamePasswordAuthenticationToken(
                                new AuthenticatedUser(userId, "DRIVER_APPLICANT"),
                                null);

                SecurityContextHolder.getContext()
                                .setAuthentication(authentication);
        }

        @AfterEach
        void tearDown() {
                SecurityContextHolder.clearContext();
        }

        @Test
        void submitApplication_shouldReturnCreated() {

                DriverApplicationRequest request = new DriverApplicationRequest(
                                "John Doe",
                                "+919876543210",
                                "DL12345",
                                "KA01AB1234",
                                "Toyota",
                                "Etios",
                                "White",
                                VehicleType.SEDAN);

                DriverApplicationResponse expected = createApplicationResponse();

                when(applicationService.submitApplication(userId, request))
                                .thenReturn(expected);

                var response = controller.submitApplication(request);

                assertEquals(HttpStatus.CREATED, response.getStatusCode());
                assertEquals(expected, response.getBody());

                verify(applicationService).submitApplication(userId, request);
        }

        @Test
        void getMyApplication_shouldReturnCurrentUsersApplication() {

                DriverApplicationResponse expected = createApplicationResponse();

                when(applicationService.getMyApplication(userId))
                                .thenReturn(expected);

                var response = controller.getMyApplication();

                assertEquals(HttpStatus.OK, response.getStatusCode());
                assertEquals(expected, response.getBody());

                verify(applicationService).getMyApplication(userId);
        }

        @Test
        void uploadDocument_shouldReturnCreated() {

                MockMultipartFile file = new MockMultipartFile(
                                "file",
                                "license.pdf",
                                "application/pdf",
                                "document".getBytes());

                DriverApplicationDocumentResponse expected = new DriverApplicationDocumentResponse(
                                UUID.randomUUID(),
                                DriverDocumentType.DRIVING_LICENSE,
                                "license.pdf",
                                "application/pdf",
                                (long) file.getSize(),
                                DocumentVerificationStatus.PENDING,
                                null,
                                Instant.now());

                when(applicationService.uploadDocument(
                                userId,
                                DriverDocumentType.DRIVING_LICENSE,
                                file)).thenReturn(expected);

                var response = controller.uploadDocument(
                                DriverDocumentType.DRIVING_LICENSE,
                                file);

                assertEquals(HttpStatus.CREATED, response.getStatusCode());
                assertEquals(expected, response.getBody());

                verify(applicationService).uploadDocument(
                                userId,
                                DriverDocumentType.DRIVING_LICENSE,
                                file);
        }

        private DriverApplicationResponse createApplicationResponse() {

                return new DriverApplicationResponse(
                                UUID.randomUUID(),
                                userId,
                                "John Doe",
                                "+919876543210",
                                "DL12345",
                                "KA01AB1234",
                                "Toyota",
                                "Etios",
                                "White",
                                VehicleType.SEDAN,
                                DriverApplicationStatus.PENDING,
                                null,
                                Instant.now(),
                                null,
                                List.of());
        }
}
