package com.ridex.auth.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ridex.auth.entity.User;
import com.ridex.auth.event.DriverApplicationApprovedEvent;
import com.ridex.auth.repository.RefreshTokenRepository;
import com.ridex.auth.repository.UserRepository;
import com.ridex.auth.utilities.UserRole;
import com.ridex.auth.utilities.UserStatus;

@ExtendWith(MockitoExtension.class)
class DriverApplicationApprovalServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @InjectMocks
    private DriverApplicationApprovalServiceImpl approvalService;

    private UUID userId;
    private DriverApplicationApprovedEvent event;
    private User applicant;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();

        event = new DriverApplicationApprovedEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                userId,
                "John Driver",
                Instant.now());

        applicant = User.builder()
                .id(userId)
                .name("John Driver")
                .email("john@example.com")
                .passwordHash("encoded-password")
                .role(UserRole.DRIVER_APPLICANT)
                .status(UserStatus.ACTIVE)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }

    @Test
    void handleApplicationApproved_shouldPromoteApplicantAndRevokeTokens() {

        when(userRepository.findById(userId))
                .thenReturn(Optional.of(applicant));

        approvalService.handleApplicationApproved(event);

        assertEquals(UserRole.DRIVER, applicant.getRole());
        assertNotNull(applicant.getUpdatedAt());

        verify(userRepository).save(applicant);
        verify(refreshTokenRepository).revokeAllByUserId(userId);
    }

    @Test
    void handleApplicationApproved_shouldIgnoreDuplicateEvent() {

        applicant.setRole(UserRole.DRIVER);

        when(userRepository.findById(userId))
                .thenReturn(Optional.of(applicant));

        approvalService.handleApplicationApproved(event);

        verify(userRepository, never()).save(any(User.class));
        verify(refreshTokenRepository, never())
                .revokeAllByUserId(any(UUID.class));
    }

    @Test
    void handleApplicationApproved_shouldRejectNonApplicantRole() {

        applicant.setRole(UserRole.RIDER);

        when(userRepository.findById(userId))
                .thenReturn(Optional.of(applicant));

        assertThrows(
                IllegalStateException.class,
                () -> approvalService.handleApplicationApproved(event));

        verify(userRepository, never()).save(any(User.class));
        verify(refreshTokenRepository, never())
                .revokeAllByUserId(any(UUID.class));
    }

    @Test
    void handleApplicationApproved_shouldRejectInactiveApplicant() {

        applicant.setStatus(UserStatus.INACTIVE);

        when(userRepository.findById(userId))
                .thenReturn(Optional.of(applicant));

        assertThrows(
                IllegalStateException.class,
                () -> approvalService.handleApplicationApproved(event));

        verify(userRepository, never()).save(any(User.class));
        verify(refreshTokenRepository, never())
                .revokeAllByUserId(any(UUID.class));
    }
}
