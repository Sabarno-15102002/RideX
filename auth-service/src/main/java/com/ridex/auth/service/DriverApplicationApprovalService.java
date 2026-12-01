package com.ridex.auth.service;

import com.ridex.auth.event.DriverApplicationApprovedEvent;

public interface DriverApplicationApprovalService {

    void handleApplicationApproved(
            DriverApplicationApprovedEvent event
    );
}
