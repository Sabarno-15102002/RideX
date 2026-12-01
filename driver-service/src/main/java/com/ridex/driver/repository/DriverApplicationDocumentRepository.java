package com.ridex.driver.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ridex.driver.entity.DriverApplicationDocument;

public interface DriverApplicationDocumentRepository
                extends JpaRepository<DriverApplicationDocument, UUID> {

        List<DriverApplicationDocument> findAllByApplication_IdOrderByUploadedAtDesc(
                        UUID applicationId);

        Optional<DriverApplicationDocument> findByIdAndApplication_UserId(
                        UUID documentId,
                        UUID userId);

        boolean existsByApplication_Id(UUID applicationId);

        Optional<DriverApplicationDocument> findByIdAndApplication_Id(
                        UUID documentId,
                        UUID applicationId);
}
