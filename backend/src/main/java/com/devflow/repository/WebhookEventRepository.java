package com.devflow.repository;

import com.devflow.entity.WebhookEvent;
import com.devflow.entity.WebhookEventStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    /** Idempotency check - GitHub retries a delivery with the same id. */
    boolean existsByDeliveryId(String deliveryId);

    Optional<WebhookEvent> findByDeliveryId(String deliveryId);

    Page<WebhookEvent> findAllByOrderByReceivedAtDesc(Pageable pageable);

    Page<WebhookEvent> findByStatusOrderByReceivedAtDesc(WebhookEventStatus status, Pageable pageable);

    List<WebhookEvent> findByStatus(WebhookEventStatus status);

    long countByStatus(WebhookEventStatus status);

    long countByReceivedAtAfter(Instant since);

    /**
     * Deliveries left mid-flight, e.g. because the process was killed while a
     * worker held them. Picked back up on startup.
     */
    List<WebhookEvent> findByStatusAndAttemptsLessThan(WebhookEventStatus status, int maxAttempts);
}
