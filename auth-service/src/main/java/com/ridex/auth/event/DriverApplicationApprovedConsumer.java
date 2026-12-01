package com.ridex.auth.event;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.ridex.auth.service.DriverApplicationApprovalService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class DriverApplicationApprovedConsumer {

    private final DriverApplicationApprovalService approvalService;

    @KafkaListener(
        topics = "driver.application.approved", 
        groupId = "auth-service", 
        containerFactory = "driverApplicationApprovedKafkaListenerContainerFactory")
    public void consume(DriverApplicationApprovedEvent event) {

        log.info(
                "Received driver application approval: eventId={}, userId={}",
                event.eventId(),
                event.userId());

        approvalService.handleApplicationApproved(event);
    }
}
