package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Record of a state-changing action (blueprint section 14, {@code audit_logs}).
 *
 * <p>{@link #actorEmail} duplicates the user's email rather than relying on the
 * {@link #user} link. An audit trail that loses its actor when the account is
 * deleted is not an audit trail, and the foreign key is nullable anyway because
 * scheduled jobs and webhooks act without a user.
 */
@Entity
@Table(name = "audit_logs", indexes = {
        @Index(name = "idx_audit_logs_user", columnList = "user_id"),
        @Index(name = "idx_audit_logs_action", columnList = "action"),
        @Index(name = "idx_audit_logs_created_at", columnList = "created_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditLog {

    @Id
    @GeneratedValue
    private UUID id;

    /** Null for actions taken by the system rather than a person. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    /** Denormalised so the entry stays meaningful if the account goes away. */
    @Column(name = "actor_email")
    private String actorEmail;

    /** Verb-object constant, e.g. {@code REPOSITORY_CONNECTED}. */
    @Column(nullable = false, length = 100)
    private String action;

    /** e.g. {@code Repository}. Together with {@link #entityId}, what was touched. */
    @Column(name = "entity_type", length = 50)
    private String entityType;

    @Column(name = "entity_id", length = 100)
    private String entityId;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "http_method", length = 10)
    private String httpMethod;

    @Column(length = 500)
    private String path;

    @Column(name = "status_code")
    private Integer statusCode;

    /** Length allows for IPv6 and a proxy chain. */
    @Column(name = "ip_address", length = 100)
    private String ipAddress;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    @Column(nullable = false)
    @Builder.Default
    private boolean success = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }
}
