package com.ridex.driver.entity;

import java.time.Instant;
import java.util.UUID;

import com.ridex.driver.utilities.DriverApplicationStatus;
import com.ridex.driver.utilities.VehicleType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "driver_applications", uniqueConstraints = {
                @UniqueConstraint(name = "uk_driver_applications_user_id", columnNames = "user_id"),
                @UniqueConstraint(name = "uk_driver_applications_license_number", columnNames = "license_number"),
                @UniqueConstraint(name = "uk_driver_applications_vehicle_registration", columnNames = "vehicle_registration_number")
}, indexes = {
                @Index(name = "idx_driver_applications_status", columnList = "status"),
                @Index(name = "idx_driver_applications_submitted_at", columnList = "submitted_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DriverApplication {

        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;

        @Column(name = "user_id", nullable = false, unique = true)
        private UUID userId;

        @Column(name = "full_name", nullable = false, length = 150)
        private String fullName;

        @Column(name = "phone_number", nullable = false, length = 20)
        private String phoneNumber;

        @Column(name = "license_number", nullable = false, unique = true, length = 50)
        private String licenseNumber;

        @Column(name = "vehicle_registration_number", nullable = false, unique = true, length = 30)
        private String vehicleRegistrationNumber;

        @Column(name = "vehicle_make", nullable = false, length = 100)
        private String vehicleMake;

        @Column(name = "vehicle_model", nullable = false, length = 100)
        private String vehicleModel;

        @Column(name = "vehicle_color", nullable = false, length = 50)
        private String vehicleColor;

        @Enumerated(EnumType.STRING)
        @Column(name = "vehicle_type", nullable = false, length = 30)
        private VehicleType vehicleType;

        @Enumerated(EnumType.STRING)
        @Column(nullable = false, length = 30)
        @Builder.Default
        private DriverApplicationStatus status = DriverApplicationStatus.PENDING;

        @Column(name = "rejection_reason", length = 1000)
        private String rejectionReason;

        @Column(name = "reviewed_by")
        private UUID reviewedBy;

        @Column(name = "reviewed_at")
        private Instant reviewedAt;

        @Column(name = "submitted_at", nullable = false)
        private Instant submittedAt;

        @Column(name = "created_at", nullable = false, updatable = false)
        private Instant createdAt;

        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt;

        @PrePersist
        protected void onCreate() {

                Instant now = Instant.now();

                if (submittedAt == null) {
                        submittedAt = now;
                }

                createdAt = now;
                updatedAt = now;
        }

        @PreUpdate
        protected void onUpdate() {
                updatedAt = Instant.now();
        }
}
