package com.ridex.driver.dto.response;

public record DocumentDownloadResponse(
        String downloadUrl,
        int expiresInSeconds
) {
}
