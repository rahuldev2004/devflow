package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A received GitHub webhook delivery (blueprint section 14,
 * {@code webhook_events}).
 *
 * <p>Every delivery is stored before any work starts, including ones whose
 * signature failed. That gives three things a queue alone cannot: replay of a
 * failed job, an audit trail of rejected requests, and idempotency -
 * {@link #deliveryId} is unique, so GitHub's automatic retries cannot cause the
 * same push to be analysed twice.
 */
@Entity
@Table(name = "webhook_events", uniqueConstraints = {
        @UniqueConstraint(name = "uk_webhook_events_delivery_id", columnNames = "delivery_id")
}, indexes = {
        @Index(name = "idx_webhook_events_status", columnList = "status"),
        @Index(name = "idx_webhook_events_repository", columnList = "repository_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WebhookEvent {

    @Id
    @GeneratedValue
    private UUID id;

    /**
     * GitHub's {@code X-GitHub-Delivery} header. Unique, which is what makes
     * retried deliveries idempotent.
     */
    @Column(name = "delivery_id", nullable = false, unique = true, length = 100)
    private String deliveryId;

    /** {@code X-GitHub-Event}: {@code pull_request}, {@code push}, {@code ping}. */
    @Column(name = "event_type", nullable = false, length = 50)
    private String eventType;

    /** {@code opened}, {@code synchronize}, {@code closed}, ... Null for events without one. */
    @Column(length = 50)
    private String action;

    /** From the payload, so a delivery for an unknown repository is still traceable. */
    @Column(name = "repository_full_name", length = 300)
    private String repositoryFullName;

    /** Null when the payload references a repository DevFlow does not track. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "repository_id")
    private Repository repository;

    @Column(name = "pull_request_number")
    private Integer pullRequestNumber;

    /**
     * Result of the HMAC-SHA256 check on {@code X-Hub-Signature-256}. False rows
     * are kept on purpose - a run of them is a signal worth seeing.
     */
    @Column(name = "signature_valid", nullable = false)
    @Builder.Default
    private boolean signatureValid = false;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private WebhookEventStatus status = WebhookEventStatus.RECEIVED;

    @Column(columnDefinition = "TEXT")
    private String payload;

    @Builder.Default
    private int attempts = 0;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @PrePersist
    protected void onCreate() {
        this.receivedAt = Instant.now();
    }
}
