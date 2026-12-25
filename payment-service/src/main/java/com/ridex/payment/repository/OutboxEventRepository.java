package com.ridex.payment.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.ridex.payment.entity.OutboxEvent;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    List<OutboxEvent> findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();

    long countByPublishedAtIsNull();

    Optional<OutboxEvent> findFirstByPublishedAtIsNullOrderByCreatedAtAsc();

    @Query("""
            SELECT MIN(e.createdAt)
            FROM OutboxEvent e
            WHERE e.publishedAt IS NULL
            """)
    Optional<Instant> findOldestUnpublishedCreatedAt();
}