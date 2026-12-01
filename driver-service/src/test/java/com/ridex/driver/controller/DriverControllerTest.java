
package com.ridex.driver.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.UUID;

import com.ridex.driver.dto.AuthenticatedUser;
import com.ridex.driver.dto.request.UpdateDriverRequest;
import com.ridex.driver.dto.request.UpdateDriverStatusRequest;
import com.ridex.driver.dto.request.UpdateVehicleRequest;
import com.ridex.driver.dto.response.DriverResponse;
import com.ridex.driver.dto.response.VehicleResponse;
import com.ridex.driver.service.DriverService;
import com.ridex.driver.service.DriverTripService;
import com.ridex.driver.utilities.DriverStatus;
import com.ridex.driver.utilities.VehicleType;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class DriverControllerTest {

    @Mock
    private DriverService driverService;

    @Mock
    private DriverTripService driverTripService;

    private DriverController controller;

    private UUID userId;
    private UUID tripId;

    @BeforeEach
    void setUp() {

        controller = new DriverController(
                driverService,
                driverTripService);

        userId = UUID.randomUUID();
        tripId = UUID.randomUUID();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthenticatedUser(userId, "DRIVER"),
                        null));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getDriver_shouldReturnCurrentDriver() {

        DriverResponse expected = new DriverResponse(
                UUID.randomUUID(),
                userId,
                "Alex",
                "LICENSE-123",
                BigDecimal.valueOf(4.8),
                DriverStatus.AVAILABLE);

        when(driverService.getDriver(userId))
                .thenReturn(expected);

        ResponseEntity<DriverResponse> response = controller.getDriver();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());

        verify(driverService).getDriver(userId);
    }

    @Test
    void updateStatus_shouldUseAuthenticatedUserId() {

        UpdateDriverStatusRequest request = new UpdateDriverStatusRequest(
                DriverStatus.AVAILABLE);

        DriverResponse expected = new DriverResponse(
                UUID.randomUUID(),
                userId,
                "Alex",
                "LICENSE-123",
                BigDecimal.valueOf(4.8),
                DriverStatus.AVAILABLE);

        when(driverService.updateMyStatus(
                userId,
                request.status())).thenReturn(expected);

        ResponseEntity<DriverResponse> response = controller.updateStatus(request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());

        verify(driverService).updateMyStatus(
                userId,
                request.status());
    }

    @Test
    void updateMyProfile_shouldUseAuthenticatedUserId() {

        UpdateDriverRequest request = new UpdateDriverRequest("Alex Updated");

        DriverResponse expected = new DriverResponse(
                UUID.randomUUID(),
                userId,
                "Alex Updated",
                "LICENSE-123",
                BigDecimal.valueOf(4.8),
                DriverStatus.AVAILABLE);

        when(driverService.updateMyProfile(userId, request))
                .thenReturn(expected);

        ResponseEntity<DriverResponse> response = controller.updateMyProfile(request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());

        verify(driverService).updateMyProfile(userId, request);
    }

    @Test
    void getVehicle_shouldUseAuthenticatedUserId() {

        VehicleResponse expected = new VehicleResponse(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "KA01AB1234",
                "Toyota",
                "Etios",
                "White",
                VehicleType.SUV);

        when(driverService.getMyVehicle(userId))
                .thenReturn(expected);

        ResponseEntity<VehicleResponse> response = controller.getVehicle();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());

        verify(driverService).getMyVehicle(userId);
    }

    @Test
    void updateVehicle_shouldUseAuthenticatedUserId() {

        UpdateVehicleRequest request = new UpdateVehicleRequest(
                "KA01AB1234",
                "Toyota",
                "Etios",
                "White",
                VehicleType.SUV);

        VehicleResponse expected = new VehicleResponse(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "KA01AB1234",
                "Toyota",
                "Etios",
                "White",
                VehicleType.SUV);

        when(driverService.updateMyVehicle(userId, request))
                .thenReturn(expected);

        ResponseEntity<VehicleResponse> response = controller.updateVehicle(request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());

        verify(driverService).updateMyVehicle(userId, request);
    }

    @Test
    void acceptTrip_shouldUseAuthenticatedUserId() {

        ResponseEntity<Void> response = controller.acceptTrip(tripId);

        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());

        verify(driverTripService).acceptTrip(userId, tripId);
    }

    @Test
    void rejectTrip_shouldUseAuthenticatedUserId() {

        ResponseEntity<Void> response = controller.rejectTrip(tripId);

        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());

        verify(driverTripService).rejectTrip(userId, tripId);
    }

    @Test
    void arriveAtPickup_shouldUseAuthenticatedUserId() {

        ResponseEntity<Void> response = controller.arriveAtPickup(tripId);

        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());

        verify(driverTripService).arriveAtPickup(userId, tripId);
    }

    @Test
    void startTrip_shouldUseAuthenticatedUserId() {

        ResponseEntity<Void> response = controller.startTrip(tripId);

        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());

        verify(driverTripService).startTrip(userId, tripId);
    }

    @Test
    void completeTrip_shouldUseAuthenticatedUserId() {

        ResponseEntity<Void> response = controller.completeTrip(tripId);

        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());

        verify(driverTripService).completeTrip(userId, tripId);
    }
}
