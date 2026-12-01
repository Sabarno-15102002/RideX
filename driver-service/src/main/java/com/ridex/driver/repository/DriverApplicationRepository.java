
package com.ridex.driver.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ridex.driver.entity.DriverApplication;
import com.ridex.driver.utilities.DriverApplicationStatus;

import jakarta.persistence.LockModeType;

public interface DriverApplicationRepository
                extends JpaRepository<DriverApplication, UUID> {

        Optional<DriverApplication> findByUserId(UUID userId);

        boolean existsByUserId(UUID userId);

        boolean existsByLicenseNumber(String licenseNumber);

        boolean existsByVehicleRegistrationNumber(
                        String vehicleRegistrationNumber);

        List<DriverApplication> findAllByStatusOrderBySubmittedAtAsc(
                        DriverApplicationStatus status);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("""
                        SELECT application
                        FROM DriverApplication application
                        WHERE application.id = :id
                        """)
        Optional<DriverApplication> findByIdForUpdate(@Param("id") UUID id);
}
