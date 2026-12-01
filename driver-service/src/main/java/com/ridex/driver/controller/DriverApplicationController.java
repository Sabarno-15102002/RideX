package com.ridex.driver.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.ridex.driver.config.SecurityUtils;
import com.ridex.driver.dto.request.DriverApplicationRequest;
import com.ridex.driver.dto.response.DriverApplicationDocumentResponse;
import com.ridex.driver.dto.response.DriverApplicationResponse;
import com.ridex.driver.service.DriverApplicationService;
import com.ridex.driver.utilities.DriverDocumentType;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/driver-applications")
@RequiredArgsConstructor
@PreAuthorize("hasRole('DRIVER_APPLICANT')")
public class DriverApplicationController {

        private final DriverApplicationService applicationService;

        @PostMapping
        public ResponseEntity<DriverApplicationResponse> submitApplication(
                        @Valid @RequestBody DriverApplicationRequest request) {

                UUID userId = SecurityUtils.getCurrentUserId();

                DriverApplicationResponse response = applicationService.submitApplication(userId, request);

                return ResponseEntity
                                .status(HttpStatus.CREATED)
                                .body(response);
        }

        @GetMapping("/me")
        public ResponseEntity<DriverApplicationResponse> getMyApplication() {

                UUID userId = SecurityUtils.getCurrentUserId();

                return ResponseEntity.ok(
                                applicationService.getMyApplication(userId));
        }

        @PostMapping(value = "/me/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
        public ResponseEntity<DriverApplicationDocumentResponse> uploadDocument(
                        @RequestParam("documentType") DriverDocumentType documentType,
                        @RequestParam("file") MultipartFile file) {

                UUID userId = SecurityUtils.getCurrentUserId();

                DriverApplicationDocumentResponse response = applicationService.uploadDocument(
                                userId,
                                documentType,
                                file);

                return ResponseEntity
                                .status(HttpStatus.CREATED)
                                .body(response);
        }
}
