package com.ridex.driver.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DriverApplicationRejectionRequest(

        @NotBlank(message = "Rejection reason is required")
        @Size(min = 5, max = 1000,
                message = "Rejection reason must contain between 5 and 1000 characters")
        String reason

) {
}
