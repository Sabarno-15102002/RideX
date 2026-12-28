
package com.ridex.driver.controller;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ridex.driver.config.SecurityUtils;
import com.ridex.driver.dto.request.CancelDriverTripRequest;
import com.ridex.driver.dto.request.UpdateDriverRequest;
import com.ridex.driver.dto.request.UpdateDriverStatusRequest;
import com.ridex.driver.dto.request.UpdateVehicleRequest;
import com.ridex.driver.dto.response.DriverResponse;
import com.ridex.driver.dto.response.VehicleResponse;
import com.ridex.driver.service.DriverService;
import com.ridex.driver.service.DriverTripService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/drivers")
@RequiredArgsConstructor
public class DriverController {

        private final DriverService driverService;
        private final DriverTripService driverTripService;

        @GetMapping("/me")
        public ResponseEntity<DriverResponse> getDriver() {

                UUID userId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                driverService.getDriver(userId));
        }

        @PatchMapping("/me/status")
        public ResponseEntity<DriverResponse> updateStatus(
                        @Valid @RequestBody UpdateDriverStatusRequest request) {

                UUID userId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                driverService.updateMyStatus(
                                                userId,
                                                request.status()));
        }

        @PutMapping("/me")
        public ResponseEntity<DriverResponse> updateMyProfile(
                        @Valid @RequestBody UpdateDriverRequest request) {

                UUID userId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                driverService.updateMyProfile(userId, request));
        }

        @GetMapping("/me/vehicle")
        public ResponseEntity<VehicleResponse> getVehicle() {

                UUID userId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                driverService.getMyVehicle(userId));
        }

        @PutMapping("/me/vehicle")
        public ResponseEntity<VehicleResponse> updateVehicle(
                        @Valid @RequestBody UpdateVehicleRequest request) {

                UUID userId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                driverService.updateMyVehicle(userId, request));
        }

        @PostMapping("/me/trips/{tripId}/accept")
        public ResponseEntity<Void> acceptTrip(
                        @PathVariable UUID tripId) {

                driverTripService.acceptTrip(
                                SecurityUtils.getCurrentUserId(),
                                tripId);

                return ResponseEntity.noContent().build();
        }

        @PostMapping("/me/trips/{tripId}/reject")
        public ResponseEntity<Void> rejectTrip(
                        @PathVariable UUID tripId) {

                driverTripService.rejectTrip(
                                SecurityUtils.getCurrentUserId(),
                                tripId);

                return ResponseEntity.noContent().build();
        }

        @PostMapping("/me/trips/{tripId}/arrive")
        public ResponseEntity<Void> arriveAtPickup(
                        @PathVariable UUID tripId) {

                driverTripService.arriveAtPickup(
                                SecurityUtils.getCurrentUserId(),
                                tripId);

                return ResponseEntity.noContent().build();
        }

        @PostMapping("/me/trips/{tripId}/start")
        public ResponseEntity<Void> startTrip(
                        @PathVariable UUID tripId) {

                driverTripService.startTrip(
                                SecurityUtils.getCurrentUserId(),
                                tripId);

                return ResponseEntity.noContent().build();
        }

        @PostMapping("/me/trips/{tripId}/complete")
        public ResponseEntity<Void> completeTrip(
                        @PathVariable UUID tripId) {

                driverTripService.completeTrip(
                                SecurityUtils.getCurrentUserId(),
                                tripId);

                return ResponseEntity.noContent().build();
        }

        @PostMapping("/me/trips/{tripId}/cancel")
        public ResponseEntity<Void> cancelTrip(
                        @PathVariable UUID tripId,
                        @Valid @RequestBody CancelDriverTripRequest request) {

                driverTripService.cancelTrip(
                                SecurityUtils.getCurrentUserId(),
                                tripId,
                                request);

                return ResponseEntity.accepted().build();
        }
}
