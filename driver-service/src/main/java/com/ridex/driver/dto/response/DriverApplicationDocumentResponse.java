package com.ridex.driver.dto.response;

import java.time.Instant;
import java.util.UUID;

import com.ridex.driver.utilities.DocumentVerificationStatus;
import com.ridex.driver.utilities.DriverDocumentType;

public record DriverApplicationDocumentResponse(

        UUID id,

        DriverDocumentType documentType,

        String originalFilename,

        String contentType,

        Long fileSize,

        DocumentVerificationStatus verificationStatus,

        String reviewerNotes,

        Instant uploadedAt
) {
}
