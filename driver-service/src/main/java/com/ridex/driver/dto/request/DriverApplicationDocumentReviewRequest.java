package com.ridex.driver.dto.request;

import com.ridex.driver.utilities.DocumentVerificationStatus;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record DriverApplicationDocumentReviewRequest(

        @NotNull(message = "Verification status is required")
        DocumentVerificationStatus status,

        @Size(max = 1000, message = "Reviewer notes cannot exceed 1000 characters")
        String reviewerNotes

) {
}
