package com.ridex.payment.repository;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ridex.payment.entity.PaymentProviderEvent;

public interface PaymentProviderEventRepository extends JpaRepository<PaymentProviderEvent, String> {

    boolean existsByProviderPaymentId(String providerPaymentId);

    @Modifying
    @Query(value = """
            INSERT INTO payment_provider_events (
                event_id,
                provider_payment_id,
                event_type,
                received_at
            )
            VALUES (
                :eventId,
                :providerPaymentId,
                :eventType,
                :receivedAt
            )
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("eventId") String eventId,
            @Param("providerPaymentId") String providerPaymentId,
            @Param("eventType") String eventType,
            @Param("receivedAt") Instant receivedAt);

    @Modifying
    @Query(value = """
            UPDATE payment_provider_events
            SET processed_at = :processedAt
            WHERE event_id = :eventId
            """, nativeQuery = true)
    int markProcessed(
            @Param("eventId") String eventId,
            @Param("processedAt") Instant processedAt);
}