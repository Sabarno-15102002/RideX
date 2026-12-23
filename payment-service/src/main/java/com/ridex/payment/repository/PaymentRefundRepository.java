package com.ridex.payment.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ridex.payment.entity.PaymentRefund;

import jakarta.persistence.LockModeType;

public interface PaymentRefundRepository extends JpaRepository<PaymentRefund, UUID> {

        Optional<PaymentRefund> findByPaymentId(UUID paymentId);

        Optional<PaymentRefund> findByProviderRefundId(String providerRefundId);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("""
                        SELECT r
                        FROM PaymentRefund r
                        WHERE r.id = :refundId
                        """)
        Optional<PaymentRefund> findByIdForUpdate(
                        @Param("refundId") UUID refundId);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("""
                        SELECT r
                        FROM PaymentRefund r
                        WHERE r.providerPaymentId = :providerPaymentId
                        """)
        Optional<PaymentRefund> findByProviderPaymentIdForUpdate(
                        @Param("providerPaymentId") String providerPaymentId);
}