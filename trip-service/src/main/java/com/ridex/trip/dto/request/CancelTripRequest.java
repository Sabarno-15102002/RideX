package com.ridex.trip.dto.request;

import com.ridex.trip.dto.CancellationReason;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CancelTripRequest(

        @NotNull(message = "Cancellation reason is required")
        CancellationReason reason,

        @Size(max = 500, message = "Description cannot exceed 500 characters")
        String description

) {}