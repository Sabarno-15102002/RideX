package com.ridex.auth.service.impl;

import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ridex.auth.entity.User;
import com.ridex.auth.event.DriverApplicationApprovedEvent;
import com.ridex.auth.repository.RefreshTokenRepository;
import com.ridex.auth.repository.UserRepository;
import com.ridex.auth.service.DriverApplicationApprovalService;
import com.ridex.auth.utilities.UserRole;
import com.ridex.auth.utilities.UserStatus;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class DriverApplicationApprovalServiceImpl
                implements DriverApplicationApprovalService {

        private final UserRepository userRepository;
        private final RefreshTokenRepository refreshTokenRepository;

        @Override
        @Transactional
        public void handleApplicationApproved(
                        DriverApplicationApprovedEvent event) {

                User user = userRepository.findById(event.userId())
                                .orElseThrow(() -> new IllegalStateException(
                                                "User not found for approved driver application"));

                // Duplicate event delivery must not revoke newly issued tokens.
                if (user.getRole() == UserRole.DRIVER) {
                        log.info(
                                        "User is already a DRIVER; ignoring duplicate approval event: userId={}",
                                        user.getId());
                        return;
                }

                if (user.getRole() != UserRole.DRIVER_APPLICANT) {
                        throw new IllegalStateException(
                                        "Only DRIVER_APPLICANT accounts can be promoted");
                }

                if (user.getStatus() != UserStatus.ACTIVE) {
                        throw new IllegalStateException(
                                        "Inactive accounts cannot be promoted to DRIVER");
                }

                user.setRole(UserRole.DRIVER);
                user.setUpdatedAt(Instant.now());

                userRepository.save(user);

                // Revoke all applicant refresh tokens.
                refreshTokenRepository.revokeAllByUserId(user.getId());

                log.info(
                                "Driver applicant promoted to DRIVER: userId={}, applicationId={}",
                                user.getId(),
                                event.applicationId());
        }
}
