
package com.ridex.driver.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ridex.driver.config.SecurityUtils;
import com.ridex.driver.dto.request.DriverApplicationDocumentReviewRequest;
import com.ridex.driver.dto.request.DriverApplicationRejectionRequest;
import com.ridex.driver.dto.response.DocumentDownloadResponse;
import com.ridex.driver.dto.response.DriverApplicationDocumentResponse;
import com.ridex.driver.dto.response.DriverApplicationResponse;
import com.ridex.driver.service.DriverApplicationAdminService;
import com.ridex.driver.utilities.DocumentVerificationStatus;
import com.ridex.driver.utilities.DriverApplicationStatus;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/admin/driver-applications")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class DriverApplicationAdminController {

        private final DriverApplicationAdminService adminService;

        @GetMapping
        public ResponseEntity<List<DriverApplicationResponse>> getApplications(
                        @RequestParam(defaultValue = "PENDING") DriverApplicationStatus status) {

                return ResponseEntity.ok(
                                adminService.getApplications(status));
        }

        @GetMapping("/{applicationId}")
        public ResponseEntity<DriverApplicationResponse> getApplication(
                        @PathVariable UUID applicationId) {

                return ResponseEntity.ok(
                                adminService.getApplication(applicationId));
        }

        @GetMapping("/{applicationId}/documents/{documentId}/download")
        public ResponseEntity<DocumentDownloadResponse> downloadDocument(
                        @PathVariable UUID applicationId,
                        @PathVariable UUID documentId) {

                return ResponseEntity.ok(
                                adminService.getDocumentDownloadUrl(
                                                applicationId,
                                                documentId));
        }

        @PatchMapping("/{applicationId}/documents/{documentId}")
        public ResponseEntity<DriverApplicationDocumentResponse> reviewDocument(
                        @PathVariable UUID applicationId,
                        @PathVariable UUID documentId,
                        @Valid @RequestBody DriverApplicationDocumentReviewRequest request) {

                if (request.status() == null
                                || request.status() == DocumentVerificationStatus.PENDING) {
                        throw new IllegalArgumentException(
                                        "Document status must be VERIFIED or REJECTED");
                }
                UUID adminId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                adminService.reviewDocument(
                                                applicationId,
                                                documentId,
                                                request,
                                                adminId));
        }

        @PostMapping("/{applicationId}/approve")
        public ResponseEntity<DriverApplicationResponse> approveApplication(
                        @PathVariable UUID applicationId) {

                UUID adminId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                adminService.approveApplication(
                                                applicationId,
                                                adminId));
        }

        @PostMapping("/{applicationId}/reject")
        public ResponseEntity<DriverApplicationResponse> rejectApplication(
                        @PathVariable UUID applicationId,
                        @Valid @RequestBody DriverApplicationRejectionRequest request) {

                UUID adminId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                adminService.rejectApplication(
                                                applicationId,
                                                request,
                                                adminId));
        }
}
