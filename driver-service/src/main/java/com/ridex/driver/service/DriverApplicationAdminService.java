
package com.ridex.driver.service;

import java.util.List;
import java.util.UUID;

import com.ridex.driver.dto.request.DriverApplicationDocumentReviewRequest;
import com.ridex.driver.dto.request.DriverApplicationRejectionRequest;
import com.ridex.driver.dto.response.DocumentDownloadResponse;
import com.ridex.driver.dto.response.DriverApplicationDocumentResponse;
import com.ridex.driver.dto.response.DriverApplicationResponse;
import com.ridex.driver.utilities.DriverApplicationStatus;

public interface DriverApplicationAdminService {

        List<DriverApplicationResponse> getApplications(
                        DriverApplicationStatus status);

        DriverApplicationResponse getApplication(UUID applicationId);

        DocumentDownloadResponse getDocumentDownloadUrl(
                        UUID applicationId,
                        UUID documentId);

        DriverApplicationDocumentResponse reviewDocument(
                        UUID applicationId,
                        UUID documentId,
                        DriverApplicationDocumentReviewRequest request,
                        UUID adminId);

        DriverApplicationResponse approveApplication(
                        UUID applicationId,
                        UUID adminId);

        DriverApplicationResponse rejectApplication(
                        UUID applicationId,
                        DriverApplicationRejectionRequest request,
                        UUID adminId);
}
