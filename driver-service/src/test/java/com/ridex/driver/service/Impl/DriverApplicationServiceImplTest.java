package com.ridex.driver.service.Impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import com.ridex.driver.dto.request.DriverApplicationRequest;
import com.ridex.driver.entity.DriverApplication;
import com.ridex.driver.entity.DriverApplicationDocument;
import com.ridex.driver.exception.ResourceAlreadyExistsException;
import com.ridex.driver.exception.ResourceNotFoundException;
import com.ridex.driver.repository.DriverApplicationDocumentRepository;
import com.ridex.driver.repository.DriverApplicationRepository;
import com.ridex.driver.repository.DriverRepository;
import com.ridex.driver.repository.VehicleRepository;
import com.ridex.driver.service.MinioStorageService;
import com.ridex.driver.service.MinioStorageService.StoredDocument;
import com.ridex.driver.utilities.DocumentVerificationStatus;
import com.ridex.driver.utilities.DriverApplicationStatus;
import com.ridex.driver.utilities.DriverDocumentType;
import com.ridex.driver.utilities.VehicleType;

@ExtendWith(MockitoExtension.class)
class DriverApplicationServiceImplTest {

        @Mock
        private DriverApplicationRepository applicationRepository;

        @Mock
        private DriverApplicationDocumentRepository documentRepository;

        @Mock
        private DriverRepository driverRepository;

        @Mock
        private VehicleRepository vehicleRepository;

        @Mock
        private MinioStorageService minioStorageService;

        @InjectMocks
        private DriverApplicationServiceImpl applicationService;

        private UUID userId;
        private UUID applicationId;

        private DriverApplicationRequest request;

        @BeforeEach
        void setUp() {

                userId = UUID.randomUUID();
                applicationId = UUID.randomUUID();

                request = new DriverApplicationRequest(
                                "John Doe",
                                "+919876543210",
                                "DL12345",
                                "KA01AB1234",
                                "Toyota",
                                "Etios",
                                "White",
                                VehicleType.SEDAN);
        }

        @Test
        void submitApplication_shouldCreateNewApplication() {

                when(applicationRepository.findByUserId(userId))
                                .thenReturn(Optional.empty());

                mockNoDuplicateIdentifiers();

                when(applicationRepository.save(any(DriverApplication.class)))
                                .thenAnswer(invocation -> {

                                        DriverApplication application = invocation.getArgument(0);

                                        application.setId(applicationId);
                                        application.setSubmittedAt(Instant.now());

                                        return application;
                                });

                when(documentRepository
                                .findAllByApplication_IdOrderByUploadedAtDesc(applicationId))
                                .thenReturn(List.of());

                var response = applicationService.submitApplication(
                                userId,
                                request);

                assertEquals(applicationId, response.id());
                assertEquals(userId, response.userId());
                assertEquals("John Doe", response.fullName());
                assertEquals("DL12345", response.licenseNumber());
                assertEquals("KA01AB1234", response.vehicleRegistrationNumber());
                assertEquals(
                                DriverApplicationStatus.PENDING,
                                response.status());

                verify(applicationRepository).save(any(DriverApplication.class));
        }

        @Test
        void submitApplication_shouldRejectDuplicatePendingApplication() {

                DriverApplication existing = DriverApplication.builder()
                                .id(applicationId)
                                .userId(userId)
                                .status(DriverApplicationStatus.PENDING)
                                .build();

                when(applicationRepository.findByUserId(userId))
                                .thenReturn(Optional.of(existing));

                assertThrows(
                                ResourceAlreadyExistsException.class,
                                () -> applicationService.submitApplication(userId, request));

                verify(applicationRepository, never()).save(any());
        }

        @Test
        void submitApplication_shouldAllowResubmissionAfterRejection() {

                DriverApplication existing = DriverApplication.builder()
                                .id(applicationId)
                                .userId(userId)
                                .fullName("John Doe")
                                .licenseNumber("DL12345")
                                .vehicleRegistrationNumber("KA01AB1234")
                                .status(DriverApplicationStatus.REJECTED)
                                .rejectionReason("Please upload a clearer document")
                                .build();

                when(applicationRepository.findByUserId(userId))
                                .thenReturn(Optional.of(existing));

                when(driverRepository.existsByLicenseNumber("DL12345"))
                                .thenReturn(false);

                when(vehicleRepository.existsByRegistrationNumber("KA01AB1234"))
                                .thenReturn(false);

                when(applicationRepository.save(any(DriverApplication.class)))
                                .thenAnswer(invocation -> invocation.getArgument(0));

                when(documentRepository
                                .findAllByApplication_IdOrderByUploadedAtDesc(applicationId))
                                .thenReturn(List.of());

                var response = applicationService.submitApplication(
                                userId,
                                request);

                assertEquals(
                                DriverApplicationStatus.PENDING,
                                response.status());

                assertNull(response.rejectionReason());

                verify(applicationRepository).save(existing);
        }

        @Test
        void submitApplication_shouldRejectDuplicateLicense() {

                when(applicationRepository.findByUserId(userId))
                                .thenReturn(Optional.empty());

                when(applicationRepository.existsByLicenseNumber("DL12345"))
                                .thenReturn(true);

                assertThrows(
                                ResourceAlreadyExistsException.class,
                                () -> applicationService.submitApplication(userId, request));

                verify(applicationRepository, never()).save(any());
        }

        @Test
        void getMyApplication_shouldReturnApplication() {

                DriverApplication application = createApplication();

                when(applicationRepository.findByUserId(userId))
                                .thenReturn(Optional.of(application));

                when(documentRepository
                                .findAllByApplication_IdOrderByUploadedAtDesc(applicationId))
                                .thenReturn(List.of());

                var response = applicationService.getMyApplication(userId);

                assertEquals(applicationId, response.id());
                assertEquals(userId, response.userId());
        }

        @Test
        void getMyApplication_shouldThrowWhenApplicationDoesNotExist() {

                when(applicationRepository.findByUserId(userId))
                                .thenReturn(Optional.empty());

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> applicationService.getMyApplication(userId));
        }

        @Test
        void uploadDocument_shouldUploadAndSaveMetadata() {

                DriverApplication application = createApplication();

                MockMultipartFile file = new MockMultipartFile(
                                "file",
                                "license.pdf",
                                "application/pdf",
                                "test document".getBytes());

                when(applicationRepository.findByUserId(userId))
                                .thenReturn(Optional.of(application));

                when(minioStorageService.upload(
                                applicationId,
                                DriverDocumentType.DRIVING_LICENSE,
                                file)).thenReturn(
                                                new StoredDocument(
                                                                applicationId + "/license/test.pdf",
                                                                "license.pdf",
                                                                "application/pdf",
                                                                file.getSize()));

                when(documentRepository.save(
                                any(DriverApplicationDocument.class))).thenAnswer(invocation -> {

                                        DriverApplicationDocument document = invocation.getArgument(0);

                                        document.setId(UUID.randomUUID());
                                        document.setUploadedAt(Instant.now());

                                        return document;
                                });

                var response = applicationService.uploadDocument(
                                userId,
                                DriverDocumentType.DRIVING_LICENSE,
                                file);

                assertEquals(
                                DriverDocumentType.DRIVING_LICENSE,
                                response.documentType());

                assertEquals(
                                DocumentVerificationStatus.PENDING,
                                response.verificationStatus());

                verify(minioStorageService).upload(
                                applicationId,
                                DriverDocumentType.DRIVING_LICENSE,
                                file);

                verify(documentRepository).save(
                                any(DriverApplicationDocument.class));
        }

        @Test
        void uploadDocument_shouldRejectWhenApplicationDoesNotExist() {

                when(applicationRepository.findByUserId(userId))
                                .thenReturn(Optional.empty());

                MockMultipartFile file = new MockMultipartFile(
                                "file",
                                "license.pdf",
                                "application/pdf",
                                "test".getBytes());

                assertThrows(
                                ResourceNotFoundException.class,
                                () -> applicationService.uploadDocument(
                                                userId,
                                                DriverDocumentType.DRIVING_LICENSE,
                                                file));

                verifyNoInteractions(minioStorageService);
        }

        private DriverApplication createApplication() {

                return DriverApplication.builder()
                                .id(applicationId)
                                .userId(userId)
                                .fullName("John Doe")
                                .phoneNumber("+919876543210")
                                .licenseNumber("DL12345")
                                .vehicleRegistrationNumber("KA01AB1234")
                                .vehicleMake("Toyota")
                                .vehicleModel("Etios")
                                .vehicleColor("White")
                                .vehicleType(VehicleType.SEDAN)
                                .status(DriverApplicationStatus.PENDING)
                                .submittedAt(Instant.now())
                                .build();
        }

        private void mockNoDuplicateIdentifiers() {

                when(applicationRepository.existsByLicenseNumber("DL12345"))
                                .thenReturn(false);

                when(applicationRepository
                                .existsByVehicleRegistrationNumber("KA01AB1234"))
                                .thenReturn(false);

                when(driverRepository.existsByLicenseNumber("DL12345"))
                                .thenReturn(false);

                when(vehicleRepository.existsByRegistrationNumber("KA01AB1234"))
                                .thenReturn(false);
        }
}
