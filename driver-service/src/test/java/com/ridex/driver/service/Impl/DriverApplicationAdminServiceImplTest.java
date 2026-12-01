package com.ridex.driver.service.Impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.driver.dto.request.DriverApplicationDocumentReviewRequest;
import com.ridex.driver.dto.request.DriverApplicationRejectionRequest;
import com.ridex.driver.entity.Driver;
import com.ridex.driver.entity.DriverApplication;
import com.ridex.driver.entity.DriverApplicationDocument;
import com.ridex.driver.entity.Vehicle;
import com.ridex.driver.event.DriverApplicationApprovedEvent;
import com.ridex.driver.exception.InvalidApplicationStateException;
import com.ridex.driver.repository.DriverApplicationDocumentRepository;
import com.ridex.driver.repository.DriverApplicationRepository;
import com.ridex.driver.repository.DriverRepository;
import com.ridex.driver.repository.VehicleRepository;
import com.ridex.driver.service.MinioStorageService;
import com.ridex.driver.service.utilities.OutboxEventService;
import com.ridex.driver.utilities.DocumentVerificationStatus;
import com.ridex.driver.utilities.DriverApplicationStatus;
import com.ridex.driver.utilities.DriverDocumentType;
import com.ridex.driver.utilities.DriverStatus;
import com.ridex.driver.utilities.VehicleType;

@ExtendWith(MockitoExtension.class)
class DriverApplicationAdminServiceImplTest {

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

    @Mock
    private OutboxEventService outboxEventService;

    @InjectMocks
    private DriverApplicationAdminServiceImpl adminService;

    private UUID applicationId;
    private UUID userId;
    private UUID adminId;
    private DriverApplication application;

    @BeforeEach
    void setUp() {

        applicationId = UUID.randomUUID();
        userId = UUID.randomUUID();
        adminId = UUID.randomUUID();

        application = DriverApplication.builder()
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

    @Test
    void approveApplication_shouldRejectWhenDocumentsAreMissing() {

        when(applicationRepository.findByIdForUpdate(applicationId))
                .thenReturn(java.util.Optional.of(application));

        when(documentRepository
                .findAllByApplication_IdOrderByUploadedAtDesc(applicationId))
                .thenReturn(List.of());

        assertThrows(
                InvalidApplicationStateException.class,
                () -> adminService.approveApplication(
                        applicationId,
                        adminId));

        verify(driverRepository, never()).save(any(Driver.class));
        verify(vehicleRepository, never()).save(any(Vehicle.class));

        verify(outboxEventService, never())
                .saveDriverApplicationApprovedEvent(
                        any(DriverApplicationApprovedEvent.class));
    }

    @Test
    void approveApplication_shouldCreateDriverVehicleAndOutboxEvent() {

        UUID driverId = UUID.randomUUID();

        when(applicationRepository.findByIdForUpdate(applicationId))
                .thenReturn(java.util.Optional.of(application));

        when(documentRepository
                .findAllByApplication_IdOrderByUploadedAtDesc(applicationId))
                .thenReturn(createVerifiedDocuments());

        when(driverRepository.existsByUserId(userId))
                .thenReturn(false);

        when(driverRepository.existsByLicenseNumber("DL12345"))
                .thenReturn(false);

        when(vehicleRepository.existsByRegistrationNumber("KA01AB1234"))
                .thenReturn(false);

        Driver savedDriver = Driver.builder()
                .id(driverId)
                .userId(userId)
                .name("John Doe")
                .licenseNumber("DL12345")
                .status(DriverStatus.OFFLINE)
                .build();

        when(driverRepository.save(any(Driver.class)))
                .thenReturn(savedDriver);

        when(applicationRepository.save(application))
                .thenReturn(application);

        var response = adminService.approveApplication(
                applicationId,
                adminId);

        assertEquals(
                DriverApplicationStatus.APPROVED,
                application.getStatus());

        assertEquals(adminId, application.getReviewedBy());
        assertNotNull(application.getReviewedAt());

        assertEquals(
                DriverApplicationStatus.APPROVED,
                response.status());

        ArgumentCaptor<Driver> driverCaptor = ArgumentCaptor.forClass(Driver.class);

        verify(driverRepository).save(driverCaptor.capture());

        assertEquals(userId, driverCaptor.getValue().getUserId());
        assertEquals("John Doe", driverCaptor.getValue().getName());
        assertEquals("DL12345", driverCaptor.getValue().getLicenseNumber());
        assertEquals(
                DriverStatus.OFFLINE,
                driverCaptor.getValue().getStatus());

        ArgumentCaptor<Vehicle> vehicleCaptor = ArgumentCaptor.forClass(Vehicle.class);

        verify(vehicleRepository).save(vehicleCaptor.capture());

        Vehicle savedVehicle = vehicleCaptor.getValue();

        assertEquals(driverId, savedVehicle.getDriverId());
        assertEquals("KA01AB1234", savedVehicle.getRegistrationNumber());
        assertEquals("Toyota", savedVehicle.getMake());
        assertEquals("Etios", savedVehicle.getModel());
        assertEquals(VehicleType.SEDAN, savedVehicle.getVehicleType());

        verify(outboxEventService)
                .saveDriverApplicationApprovedEvent(
                        any(DriverApplicationApprovedEvent.class));
    }

    @Test
    void reviewDocument_shouldUpdateVerificationStatus() {

        UUID documentId = UUID.randomUUID();

        DriverApplicationDocument document = DriverApplicationDocument.builder()
                .id(documentId)
                .application(application)
                .documentType(DriverDocumentType.DRIVING_LICENSE)
                .objectKey("application/license.pdf")
                .originalFilename("license.pdf")
                .contentType("application/pdf")
                .fileSize(100L)
                .verificationStatus(
                        DocumentVerificationStatus.PENDING)
                .uploadedAt(Instant.now())
                .build();

        when(applicationRepository.findByIdForUpdate(applicationId))
                .thenReturn(java.util.Optional.of(application));

        when(documentRepository.findByIdAndApplication_Id(
                documentId,
                applicationId))
                .thenReturn(java.util.Optional.of(document));

        when(documentRepository.save(document))
                .thenReturn(document);

        var response = adminService.reviewDocument(
                applicationId,
                documentId,
                new DriverApplicationDocumentReviewRequest(
                        DocumentVerificationStatus.VERIFIED,
                        "Document details checked"),
                adminId);

        assertEquals(
                DocumentVerificationStatus.VERIFIED,
                document.getVerificationStatus());

        assertEquals(adminId, document.getReviewedBy());
        assertEquals("Document details checked", document.getReviewerNotes());
        assertNotNull(document.getReviewedAt());

        assertEquals(
                DocumentVerificationStatus.VERIFIED,
                response.verificationStatus());
    }

    @Test
    void rejectApplication_shouldSaveReasonAndReviewer() {

        when(applicationRepository.findByIdForUpdate(applicationId))
                .thenReturn(java.util.Optional.of(application));

        when(applicationRepository.save(application))
                .thenReturn(application);

        when(documentRepository
                .findAllByApplication_IdOrderByUploadedAtDesc(applicationId))
                .thenReturn(List.of());

        var response = adminService.rejectApplication(
                applicationId,
                new DriverApplicationRejectionRequest(
                        "Driving licence details do not match"),
                adminId);

        assertEquals(
                DriverApplicationStatus.REJECTED,
                application.getStatus());

        assertEquals(
                "Driving licence details do not match",
                application.getRejectionReason());

        assertEquals(adminId, application.getReviewedBy());
        assertNotNull(application.getReviewedAt());

        assertEquals(
                DriverApplicationStatus.REJECTED,
                response.status());

        verify(driverRepository, never()).save(any(Driver.class));
        verify(vehicleRepository, never()).save(any(Vehicle.class));
    }

    private List<DriverApplicationDocument> createVerifiedDocuments() {

        return java.util.Arrays.stream(DriverDocumentType.values())
                .map(type -> DriverApplicationDocument.builder()
                        .id(UUID.randomUUID())
                        .application(application)
                        .documentType(type)
                        .objectKey("application/" + type.name() + ".pdf")
                        .originalFilename(type.name() + ".pdf")
                        .contentType("application/pdf")
                        .fileSize(100L)
                        .verificationStatus(
                                DocumentVerificationStatus.VERIFIED)
                        .uploadedAt(Instant.now())
                        .build())
                .toList();
    }
}
