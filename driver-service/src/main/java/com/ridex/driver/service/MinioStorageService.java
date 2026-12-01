
package com.ridex.driver.service;

import java.io.InputStream;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.ridex.driver.utilities.DriverDocumentType;

import io.minio.BucketExistsArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.http.Method;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class MinioStorageService {

        private static final long MAX_FILE_SIZE = 10 * 1024 * 1024L;

        private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
                        "application/pdf",
                        "image/jpeg",
                        "image/png");

        private final MinioClient internalMinioClient;
        private final MinioClient publicMinioClient;

        @Value("${storage.minio.bucket}")
        private String bucket;

        @Value("${storage.minio.presigned-url-expiry-seconds:600}")
        private int presignedUrlExpirySeconds;

        public MinioStorageService(
                        @Qualifier("internalMinioClient") MinioClient internalMinioClient,
                        @Qualifier("publicMinioClient") MinioClient publicMinioClient) {

                this.internalMinioClient = internalMinioClient;
                this.publicMinioClient = publicMinioClient;
        }

        public StoredDocument upload(
                        UUID applicationId,
                        DriverDocumentType documentType,
                        MultipartFile file) {

                validateFile(file);

                String contentType = file.getContentType();

                String extension = switch (contentType) {
                        case "application/pdf" -> ".pdf";
                        case "image/jpeg" -> ".jpg";
                        case "image/png" -> ".png";
                        default -> throw new IllegalArgumentException(
                                        "Unsupported document format");
                };

                String objectKey = applicationId + "/"
                                + documentType.name().toLowerCase()
                                + "/"
                                + UUID.randomUUID()
                                + extension;

                try {
                        ensureBucketExists();

                        try (InputStream inputStream = file.getInputStream()) {

                                internalMinioClient.putObject(
                                                PutObjectArgs.builder()
                                                                .bucket(bucket)
                                                                .object(objectKey)
                                                                .stream(
                                                                                inputStream,
                                                                                file.getSize(),
                                                                                -1)
                                                                .contentType(contentType)
                                                                .build());
                        }

                        return new StoredDocument(
                                        objectKey,
                                        sanitizeFilename(file.getOriginalFilename()),
                                        contentType,
                                        file.getSize());

                } catch (Exception exception) {

                        log.error(
                                        "Document upload failed for application {}",
                                        applicationId,
                                        exception);

                        throw new IllegalStateException(
                                        "Document upload failed",
                                        exception);
                }
        }

        public String generateDownloadUrl(String objectKey) {

                try {
                        return publicMinioClient.getPresignedObjectUrl(
                                        GetPresignedObjectUrlArgs.builder()
                                                        .method(Method.GET)
                                                        .bucket(bucket)
                                                        .object(objectKey)
                                                        .expiry(
                                                                        presignedUrlExpirySeconds,
                                                                        TimeUnit.SECONDS)
                                                        .build());

                } catch (Exception exception) {

                        log.error(
                                        "Failed to generate document download URL",
                                        exception);

                        throw new IllegalStateException(
                                        "Could not generate document download URL",
                                        exception);
                }
        }

        public void delete(String objectKey) {

                try {
                        internalMinioClient.removeObject(
                                        RemoveObjectArgs.builder()
                                                        .bucket(bucket)
                                                        .object(objectKey)
                                                        .build());

                } catch (Exception exception) {

                        log.error("Document deletion failed");

                        throw new IllegalStateException(
                                        "Could not delete document",
                                        exception);
                }
        }

        private void ensureBucketExists() throws Exception {

                boolean exists = internalMinioClient.bucketExists(
                                BucketExistsArgs.builder()
                                                .bucket(bucket)
                                                .build());

                if (!exists) {
                        internalMinioClient.makeBucket(
                                        MakeBucketArgs.builder()
                                                        .bucket(bucket)
                                                        .build());
                }
        }

        private void validateFile(MultipartFile file) {

                String contentType = file.getContentType();

                if (contentType == null
                                || !ALLOWED_CONTENT_TYPES.contains(contentType)) {
                        throw new IllegalArgumentException(
                                        "Only PDF, JPEG and PNG documents are supported");
                }

                if (file == null || file.isEmpty()) {
                        throw new IllegalArgumentException(
                                        "Document file is required");
                }

                if (file.getSize() > MAX_FILE_SIZE) {
                        throw new IllegalArgumentException(
                                        "Maximum document size is 10 MB");
                }

                if (!ALLOWED_CONTENT_TYPES.contains(file.getContentType())) {
                        throw new IllegalArgumentException(
                                        "Only PDF, JPEG and PNG documents are supported");
                }
        }

        private String sanitizeFilename(String filename) {

                if (filename == null || filename.isBlank()) {
                        return "document";
                }

                String sanitized = filename.replaceAll(
                                "[^a-zA-Z0-9._-]",
                                "_");

                return sanitized.length() > 255
                                ? sanitized.substring(0, 255)
                                : sanitized;
        }

        public record StoredDocument(
                        String objectKey,
                        String originalFilename,
                        String contentType,
                        long fileSize) {
        }
}
