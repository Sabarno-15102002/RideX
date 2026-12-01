package com.ridex.driver.service.Impl;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.ridex.driver.dto.request.DriverApplicationRequest;
import com.ridex.driver.dto.response.DriverApplicationDocumentResponse;
import com.ridex.driver.dto.response.DriverApplicationResponse;
import com.ridex.driver.entity.DriverApplication;
import com.ridex.driver.entity.DriverApplicationDocument;
import com.ridex.driver.exception.ResourceAlreadyExistsException;
import com.ridex.driver.exception.ResourceNotFoundException;
import com.ridex.driver.repository.DriverApplicationDocumentRepository;
import com.ridex.driver.repository.DriverApplicationRepository;
import com.ridex.driver.repository.DriverRepository;
import com.ridex.driver.repository.VehicleRepository;
import com.ridex.driver.service.DriverApplicationService;
import com.ridex.driver.service.MinioStorageService;
import com.ridex.driver.service.MinioStorageService.StoredDocument;
import com.ridex.driver.utilities.DocumentVerificationStatus;
import com.ridex.driver.utilities.DriverApplicationStatus;
import com.ridex.driver.utilities.DriverDocumentType;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class DriverApplicationServiceImpl
                implements DriverApplicationService {

        private final DriverApplicationRepository applicationRepository;

        private final DriverApplicationDocumentRepository documentRepository;

        private final DriverRepository driverRepository;

        private final VehicleRepository vehicleRepository;

        private final MinioStorageService minioStorageService;

        @Override
        @Transactional
        public DriverApplicationResponse submitApplication(
                        UUID userId,
                        DriverApplicationRequest request) {

                String licenseNumber = normalizeIdentifier(request.licenseNumber());

                String registrationNumber = normalizeIdentifier(
                                request.vehicleRegistrationNumber());

                DriverApplication application = applicationRepository.findByUserId(userId)
                                .orElse(null);

                if (application != null
                                && application.getStatus() != DriverApplicationStatus.REJECTED) {

                        throw new ResourceAlreadyExistsException(
                                        "An application already exists and cannot be resubmitted");
                }

                validateUniqueIdentifiers(
                                application,
                                licenseNumber,
                                registrationNumber);

                if (application != null) {

                        List<DriverApplicationDocument> previousDocuments = documentRepository
                                        .findAllByApplication_IdOrderByUploadedAtDesc(
                                                        application.getId());

                        for (DriverApplicationDocument document : previousDocuments) {
                                document.setVerificationStatus(
                                                DocumentVerificationStatus.PENDING);
                                document.setReviewerNotes(null);
                                document.setReviewedBy(null);
                                document.setReviewedAt(null);
                        }

                        documentRepository.saveAll(previousDocuments);
                }

                if (application == null) {

                        application = DriverApplication.builder()
                                        .userId(userId)
                                        .build();
                }

                application.setFullName(request.fullName().trim());
                application.setPhoneNumber(request.phoneNumber().trim());
                application.setLicenseNumber(licenseNumber);
                application.setVehicleRegistrationNumber(registrationNumber);
                application.setVehicleMake(request.vehicleMake().trim());
                application.setVehicleModel(request.vehicleModel().trim());
                application.setVehicleColor(request.vehicleColor().trim());
                application.setVehicleType(request.vehicleType());

                application.setStatus(DriverApplicationStatus.PENDING);
                application.setRejectionReason(null);
                application.setReviewedBy(null);
                application.setReviewedAt(null);
                application.setSubmittedAt(Instant.now());

                DriverApplication saved = applicationRepository.save(application);

                return toApplicationResponse(saved);
        }

        @Override
        @Transactional(readOnly = true)
        public DriverApplicationResponse getMyApplication(UUID userId) {

                DriverApplication application = applicationRepository.findByUserId(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Driver application not found"));

                return toApplicationResponse(application);
        }

        @Override
        @Transactional
        public DriverApplicationDocumentResponse uploadDocument(
                        UUID userId,
                        DriverDocumentType documentType,
                        MultipartFile file) {

                DriverApplication application = applicationRepository.findByUserId(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Submit your application before uploading documents"));

                if (application.getStatus() != DriverApplicationStatus.PENDING) {

                        throw new IllegalArgumentException(
                                        "Documents can only be uploaded while the application is pending");
                }

                StoredDocument storedDocument = minioStorageService.upload(
                                application.getId(),
                                documentType,
                                file);

                DriverApplicationDocument document = DriverApplicationDocument.builder()
                                .application(application)
                                .documentType(documentType)
                                .objectKey(storedDocument.objectKey())
                                .originalFilename(
                                                storedDocument.originalFilename())
                                .contentType(storedDocument.contentType())
                                .fileSize(storedDocument.fileSize())
                                .build();

                try {

                        DriverApplicationDocument saved = documentRepository.save(document);

                        return toDocumentResponse(saved);

                } catch (RuntimeException exception) {

                        try {
                                minioStorageService.delete(
                                                storedDocument.objectKey());
                        } catch (RuntimeException cleanupException) {
                                exception.addSuppressed(cleanupException);
                                log.error(
                                                "Could not clean up uploaded document after database failure");
                        }

                        throw exception;
                }
        }

        private void validateUniqueIdentifiers(
                        DriverApplication existingApplication,
                        String licenseNumber,
                        String registrationNumber) {

                boolean sameLicense = existingApplication != null
                                && Objects.equals(
                                                existingApplication.getLicenseNumber(),
                                                licenseNumber);

                boolean sameRegistration = existingApplication != null
                                && Objects.equals(
                                                existingApplication.getVehicleRegistrationNumber(),
                                                registrationNumber);

                if (!sameLicense
                                && applicationRepository.existsByLicenseNumber(
                                                licenseNumber)) {

                        throw new ResourceAlreadyExistsException(
                                        "This driving licence is already associated with an application");
                }

                if (!sameRegistration
                                && applicationRepository
                                                .existsByVehicleRegistrationNumber(
                                                                registrationNumber)) {

                        throw new ResourceAlreadyExistsException(
                                        "This vehicle registration is already associated with an application");
                }

                if (driverRepository.existsByLicenseNumber(licenseNumber)) {
                        throw new ResourceAlreadyExistsException(
                                        "This driving licence is already registered");
                }

                if (vehicleRepository.existsByRegistrationNumber(
                                registrationNumber)) {

                        throw new ResourceAlreadyExistsException(
                                        "This vehicle registration is already registered");
                }
        }

        private String normalizeIdentifier(String value) {

                return value.trim()
                                .replaceAll("\\s+", "")
                                .toUpperCase(Locale.ROOT);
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
