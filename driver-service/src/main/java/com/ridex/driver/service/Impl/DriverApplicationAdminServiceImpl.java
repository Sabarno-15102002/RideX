package com.ridex.driver.service.Impl;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.driver.dto.request.DriverApplicationDocumentReviewRequest;
import com.ridex.driver.dto.request.DriverApplicationRejectionRequest;
import com.ridex.driver.dto.response.DocumentDownloadResponse;
import com.ridex.driver.dto.response.DriverApplicationDocumentResponse;
import com.ridex.driver.dto.response.DriverApplicationResponse;
import com.ridex.driver.entity.Driver;
import com.ridex.driver.entity.DriverApplication;
import com.ridex.driver.entity.DriverApplicationDocument;
import com.ridex.driver.entity.Vehicle;
import com.ridex.driver.event.DriverApplicationApprovedEvent;
import com.ridex.driver.exception.InvalidApplicationStateException;
import com.ridex.driver.exception.ResourceAlreadyExistsException;
import com.ridex.driver.exception.ResourceNotFoundException;
import com.ridex.driver.repository.DriverApplicationDocumentRepository;
import com.ridex.driver.repository.DriverApplicationRepository;
import com.ridex.driver.repository.DriverRepository;
import com.ridex.driver.repository.VehicleRepository;
import com.ridex.driver.service.DriverApplicationAdminService;
import com.ridex.driver.service.MinioStorageService;
import com.ridex.driver.service.utilities.OutboxEventService;
import com.ridex.driver.utilities.DocumentVerificationStatus;
import com.ridex.driver.utilities.DriverApplicationStatus;
import com.ridex.driver.utilities.DriverDocumentType;
import com.ridex.driver.utilities.DriverStatus;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class DriverApplicationAdminServiceImpl
                implements DriverApplicationAdminService {

        private static final Set<DriverDocumentType> REQUIRED_DOCUMENTS = EnumSet.allOf(DriverDocumentType.class);

        private final DriverApplicationRepository applicationRepository;
        private final DriverApplicationDocumentRepository documentRepository;
        private final DriverRepository driverRepository;
        private final VehicleRepository vehicleRepository;
        private final MinioStorageService minioStorageService;
        private final OutboxEventService outboxEventService;

        @Value("${storage.minio.presigned-url-expiry-seconds:600}")
        private int downloadUrlExpirySeconds;

        @Override
        @Transactional(readOnly = true)
        public List<DriverApplicationResponse> getApplications(
                        DriverApplicationStatus status) {

                return applicationRepository
                                .findAllByStatusOrderBySubmittedAtAsc(status)
                                .stream()
                                .map(this::toApplicationResponse)
                                .toList();
        }

        @Override
        @Transactional(readOnly = true)
        public DriverApplicationResponse getApplication(UUID applicationId) {

                DriverApplication application = findApplication(applicationId);

                return toApplicationResponse(application);
        }

        @Override
        @Transactional(readOnly = true)
        public DocumentDownloadResponse getDocumentDownloadUrl(
                        UUID applicationId,
                        UUID documentId) {

                findApplication(applicationId);

                DriverApplicationDocument document = documentRepository
                                .findByIdAndApplication_Id(documentId, applicationId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Document not found for this application"));

                String downloadUrl = minioStorageService.generateDownloadUrl(
                                document.getObjectKey());

                return new DocumentDownloadResponse(
                                downloadUrl,
                                downloadUrlExpirySeconds);
        }

        @Override
        @Transactional
        public DriverApplicationDocumentResponse reviewDocument(
                        UUID applicationId,
                        UUID documentId,
                        DriverApplicationDocumentReviewRequest request,
                        UUID adminId) {

                DriverApplication application = findApplicationForUpdate(applicationId);

                requirePendingApplication(application);

                if (request.status() == DocumentVerificationStatus.PENDING) {
                        throw new IllegalArgumentException(
                                        "Document status must be VERIFIED or REJECTED");
                }

                DriverApplicationDocument document = documentRepository
                                .findByIdAndApplication_Id(documentId, applicationId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Document not found for this application"));

                document.setVerificationStatus(request.status());
                document.setReviewerNotes(normalizeNotes(request.reviewerNotes()));
                document.setReviewedBy(adminId);
                document.setReviewedAt(Instant.now());

                DriverApplicationDocument saved = documentRepository.save(document);

                return toDocumentResponse(saved);
        }

        @Override
        @Transactional
        public DriverApplicationResponse approveApplication(
                        UUID applicationId,
                        UUID adminId) {

                DriverApplication application = findApplicationForUpdate(applicationId);

                requirePendingApplication(application);

                validateRequiredDocuments(applicationId);

                if (driverRepository.existsByUserId(application.getUserId())) {
                        throw new ResourceAlreadyExistsException(
                                        "An operational driver already exists for this user");
                }

                if (driverRepository.existsByLicenseNumber(
                                application.getLicenseNumber())) {
                        throw new ResourceAlreadyExistsException(
                                        "This driving licence is already registered");
                }

                if (vehicleRepository.existsByRegistrationNumber(
                                application.getVehicleRegistrationNumber())) {
                        throw new ResourceAlreadyExistsException(
                                        "This vehicle registration is already registered");
                }

                Driver driver = Driver.builder()
                                .userId(application.getUserId())
                                .name(application.getFullName())
                                .licenseNumber(application.getLicenseNumber())
                                .rating(new BigDecimal("5.00"))
                                .status(DriverStatus.OFFLINE)
                                .build();

                Driver savedDriver = driverRepository.save(driver);

                Vehicle vehicle = Vehicle.builder()
                                .driverId(savedDriver.getId())
                                .registrationNumber(
                                                application.getVehicleRegistrationNumber())
                                .make(application.getVehicleMake())
                                .model(application.getVehicleModel())
                                .color(application.getVehicleColor())
                                .vehicleType(application.getVehicleType())
                                .build();

                vehicleRepository.save(vehicle);

                Instant approvedAt = Instant.now();

                application.setStatus(DriverApplicationStatus.APPROVED);
                application.setReviewedBy(adminId);
                application.setReviewedAt(approvedAt);
                application.setRejectionReason(null);

                applicationRepository.save(application);

                DriverApplicationApprovedEvent event = new DriverApplicationApprovedEvent(
                                UUID.randomUUID(),
                                application.getId(),
                                application.getUserId(),
                                application.getFullName(),
                                approvedAt);

                // The outbox record is saved in the same database transaction.
                outboxEventService.saveDriverApplicationApprovedEvent(event);

                log.info(
                                "Driver application approved: applicationId={}, driverId={}, userId={}",
                                application.getId(),
                                savedDriver.getId(),
                                application.getUserId());

                return toApplicationResponse(application);
        }

        @Override
        @Transactional
        public DriverApplicationResponse rejectApplication(
                        UUID applicationId,
                        DriverApplicationRejectionRequest request,
                        UUID adminId) {

                DriverApplication application = findApplicationForUpdate(applicationId);

                requirePendingApplication(application);

                String reason = request.reason().trim();

                if (reason.isBlank()) {
                        throw new IllegalArgumentException(
                                        "Rejection reason is required");
                }

                application.setStatus(DriverApplicationStatus.REJECTED);
                application.setRejectionReason(reason);
                application.setReviewedBy(adminId);
                application.setReviewedAt(Instant.now());

                DriverApplication saved = applicationRepository.save(application);

                return toApplicationResponse(saved);
        }

        private void validateRequiredDocuments(UUID applicationId) {

                List<DriverApplicationDocument> documents = documentRepository
                                .findAllByApplication_IdOrderByUploadedAtDesc(applicationId);

                /*
                 * Multiple uploads of the same document type are allowed.
                 * The most recently uploaded version is the one that must be verified.
                 */
                Map<DriverDocumentType, DriverApplicationDocument> latestDocuments = new EnumMap<>(
                                DriverDocumentType.class);

                for (DriverApplicationDocument document : documents) {
                        latestDocuments.putIfAbsent(
                                        document.getDocumentType(),
                                        document);
                }

                for (DriverDocumentType requiredType : REQUIRED_DOCUMENTS) {

                        DriverApplicationDocument document = latestDocuments.get(requiredType);

                        if (document == null) {
                                throw new InvalidApplicationStateException(
                                                "Required document is missing: " + requiredType);
                        }

                        if (document.getVerificationStatus() != DocumentVerificationStatus.VERIFIED) {

                                throw new InvalidApplicationStateException(
                                                "Required document is not verified: " + requiredType);
                        }
                }
        }

        private void requirePendingApplication(
                        DriverApplication application) {

                if (application.getStatus() != DriverApplicationStatus.PENDING) {
                        throw new InvalidApplicationStateException(
                                        "Only pending applications can be reviewed");
                }
        }

        private DriverApplication findApplication(UUID applicationId) {

                return applicationRepository.findById(applicationId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver application not found"));
        }

        private DriverApplication findApplicationForUpdate(UUID applicationId) {

                return applicationRepository.findByIdForUpdate(applicationId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver application not found"));
        }

        private String normalizeNotes(String notes) {

                if (notes == null || notes.isBlank()) {
                        return null;
                }

                return notes.trim();
        }

        private DriverApplicationResponse toApplicationResponse(
                        DriverApplication application) {

                List<DriverApplicationDocumentResponse> documents = documentRepository
                                .findAllByApplication_IdOrderByUploadedAtDesc(
                                                application.getId())
                                .stream()
                                .map(this::toDocumentResponse)
                                .toList();

                return new DriverApplicationResponse(
                                application.getId(),
                                application.getUserId(),
                                application.getFullName(),
                                application.getPhoneNumber(),
                                application.getLicenseNumber(),
                                application.getVehicleRegistrationNumber(),
                                application.getVehicleMake(),
                                application.getVehicleModel(),
                                application.getVehicleColor(),
                                application.getVehicleType(),
                                application.getStatus(),
                                application.getRejectionReason(),
                                application.getSubmittedAt(),
                                application.getReviewedAt(),
                                documents);
        }

        private DriverApplicationDocumentResponse toDocumentResponse(
                        DriverApplicationDocument document) {

                return new DriverApplicationDocumentResponse(
                                document.getId(),
                                document.getDocumentType(),
                                document.getOriginalFilename(),
                                document.getContentType(),
                                document.getFileSize(),
                                document.getVerificationStatus(),
                                document.getReviewerNotes(),
                                document.getUploadedAt());
        }
}
