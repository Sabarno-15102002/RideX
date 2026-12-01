package com.ridex.driver.service;

import java.util.UUID;

import org.springframework.web.multipart.MultipartFile;

import com.ridex.driver.dto.request.DriverApplicationRequest;
import com.ridex.driver.dto.response.DriverApplicationDocumentResponse;
import com.ridex.driver.dto.response.DriverApplicationResponse;
import com.ridex.driver.utilities.DriverDocumentType;

public interface DriverApplicationService {

    DriverApplicationResponse submitApplication(
            UUID userId,
            DriverApplicationRequest request
    );

    DriverApplicationResponse getMyApplication(UUID userId);

    DriverApplicationDocumentResponse uploadDocument(
            UUID userId,
            DriverDocumentType documentType,
            MultipartFile file
    );
}
