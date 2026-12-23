package com.ridex.payment.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ridex.payment.entity.UnmatchedProviderWebhook;

public interface UnmatchedProviderWebhookRepository extends JpaRepository<UnmatchedProviderWebhook, UUID> {

        Optional<UnmatchedProviderWebhook> findByProviderAndEventId(
                        String provider,
                        String eventId);

        @Modifying
        @Query(value = """
                        INSERT INTO unmatched_provider_webhooks (
                            id,
                            provider,
                            event_id,
                            event_type,
                            provider_payment_id,
                            provider_refund_id,
                            refund_status,
                            amount_paise,
                            currency,
                            failure_reason,
                            raw_payload,
                            status,
                            retry_count,
                            max_retries,
                            first_received_at,
                            next_attempt_at,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            :id,
                            :provider,
                            :eventId,
                            :eventType,
                            :providerPaymentId,
                            :providerRefundId,
                            :refundStatus,
                            :amountPaise,
                            :currency,
                            :failureReason,
                            :rawPayload,
                            'PENDING',
                            0,
                            10,
                            :now,
                            :now,
                            :now,
                            :now
                        )
                        ON CONFLICT (provider, event_id) DO NOTHING
                        """, nativeQuery = true)
        int insertIfAbsent(
                        @Param("id") UUID id,
                        @Param("provider") String provider,
                        @Param("eventId") String eventId,
                        @Param("eventType") String eventType,
                        @Param("providerPaymentId") String providerPaymentId,
                        @Param("providerRefundId") String providerRefundId,
                        @Param("refundStatus") String refundStatus,
                        @Param("amountPaise") long amountPaise,
                        @Param("currency") String currency,
                        @Param("failureReason") String failureReason,
                        @Param("rawPayload") String rawPayload,
                        @Param("now") Instant now);

        @Query(value = """
                        SELECT *
                        FROM unmatched_provider_webhooks
                        WHERE status IN ('PENDING', 'RETRYING')
                          AND next_attempt_at <= :now
                        ORDER BY next_attempt_at ASC
                        LIMIT 50
                        FOR UPDATE SKIP LOCKED
                        """, nativeQuery = true)
        List<UnmatchedProviderWebhook> findDueForUpdate(
                        @Param("now") Instant now);

        @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
        @Query("""
                        SELECT w
                        FROM UnmatchedProviderWebhook w
                        WHERE w.id = :id
                        """)
        Optional<UnmatchedProviderWebhook> findByIdForUpdate(
                        @Param("id") UUID id);
}