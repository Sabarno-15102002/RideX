package com.ridex.payment.service.Impl;

import org.springframework.stereotype.Service;

import com.ridex.payment.dto.PaymentProviderRefundWebhook;
import com.ridex.payment.exception.ResourceNotFoundException;
import com.ridex.payment.service.PaymentRefundWebhookService;
import com.ridex.payment.service.UnmatchedWebhookQuarantineService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PaymentRefundWebhookServiceImpl
                implements PaymentRefundWebhookService {

        private final PaymentRefundWebhookProcessor processor;
        private final UnmatchedWebhookQuarantineService quarantineService;

        /*
         * Normal processing entry point.
         * Used by internal tests and reconciliation.
         */
        @Override
        public void process(PaymentProviderRefundWebhook webhook) {
                processor.process(webhook);
        }

        /*
         * External webhook entry point.
         *
         * Only unmatched-resource errors are quarantined.
         * Other failures propagate so the provider can retry.
         */
        @Override
        public void process(
                        PaymentProviderRefundWebhook webhook,
                        String provider,
                        String rawPayload) {

                try {

                        processor.process(webhook);

                } catch (ResourceNotFoundException ex) {

                        quarantineService.quarantine(
                                        provider,
                                        webhook,
                                        rawPayload,
                                        ex.getMessage());
                }
        }
}