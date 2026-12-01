package com.ridex.driver.dto.request;

import com.ridex.driver.utilities.VehicleType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record DriverApplicationRequest(

        @NotBlank
        @Size(max = 150)
        String fullName,

        @NotBlank
        @Pattern(regexp = "^\\+?[1-9]\\d{7,14}$")
        String phoneNumber,

        @NotBlank
        @Size(min = 4, max = 50)
        @Pattern(regexp = "^[a-zA-Z0-9 -]+$")
        String licenseNumber,

        @NotBlank
        @Size(min = 4, max = 30)
        @Pattern(regexp = "^[a-zA-Z0-9 -]+$")
        String vehicleRegistrationNumber,

        @NotBlank
        @Size(max = 100)
        String vehicleMake,

        @NotBlank
        @Size(max = 100)
        String vehicleModel,

        @NotBlank
        @Size(max = 50)
        String vehicleColor,

        @NotNull
        VehicleType vehicleType
) {
}
