package com.ridex.driver.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.ridex.driver.utilities.DriverApplicationStatus;
import com.ridex.driver.utilities.VehicleType;

public record DriverApplicationResponse(

        UUID id,

        UUID userId,

        String fullName,

        String phoneNumber,

        String licenseNumber,

        String vehicleRegistrationNumber,

        String vehicleMake,

        String vehicleModel,

        String vehicleColor,

        VehicleType vehicleType,

        DriverApplicationStatus status,

        String rejectionReason,

        Instant submittedAt,

        Instant reviewedAt,

        List<DriverApplicationDocumentResponse> documents
) {
}
