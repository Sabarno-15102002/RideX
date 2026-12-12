package com.ridex.trip.controller;

import java.util.Set;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ridex.trip.dto.TripStatus;
import com.ridex.trip.entity.RiderIdentity;
import com.ridex.trip.entity.Trip;
import com.ridex.trip.repository.RiderIdentityRepository;
import com.ridex.trip.repository.TripRepository;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/internal/trips")
@RequiredArgsConstructor
public class InternalTripLocationController {

        private static final Set<TripStatus> LOCATION_VISIBLE_STATUSES = Set.of(
                        TripStatus.DRIVER_ARRIVING,
                        TripStatus.DRIVER_ARRIVED,
                        TripStatus.TRIP_STARTED);

        private final TripRepository tripRepository;
        private final RiderIdentityRepository riderIdentityRepository;

        @GetMapping("/{tripId}/location-access")
        @PreAuthorize("hasRole('INTERNAL_SERVICE')")
        public ResponseEntity<Void> verifyLocationAccess(
                        @PathVariable UUID tripId,
                        @RequestParam UUID riderUserId,
                        @RequestParam UUID driverId) {

                RiderIdentity riderIdentity = riderIdentityRepository.findById(riderUserId)
                                .orElse(null);

                Trip trip = tripRepository.findById(tripId)
                                .orElse(null);

                if (riderIdentity == null || trip == null) {
                        return ResponseEntity.status(403).build();
                }

                boolean authorized = trip.getRiderId().equals(riderIdentity.getRiderId())
                                && driverId.equals(trip.getDriverId())
                                && LOCATION_VISIBLE_STATUSES.contains(trip.getStatus());

                if (!authorized) {
                        return ResponseEntity.status(403).build();
                }

                return ResponseEntity.noContent().build();
        }
}