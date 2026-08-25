package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * One analysis run over one pull request (blueprint section 14,
 * {@code code_reviews}).
 *
 * <p>Deliberately many-to-one with {@link PullRequest} rather than one-to-one:
 * every push to a branch triggers a fresh run, and keeping the history is what
 * makes "quality over time" charts possible. The newest completed review is the
 * one the UI shows.
 */
@Entity
@Table(name = "code_reviews", indexes = {
        @Index(name = "idx_code_reviews_pull_request", columnList = "pull_request_id"),
        @Index(name = "idx_code_reviews_status", columnList = "status")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CodeReview {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pull_request_id", nullable = false)
    private PullRequest pullRequest;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private AnalysisStatus status = AnalysisStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_source", nullable = false)
    @Builder.Default
    private ReviewTrigger triggerSource = ReviewTrigger.WEBHOOK;

    /** Null for webhook and scheduled runs, which have no human actor. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "triggered_by")
    private User triggeredBy;

    // --- Scores, 0-100, one per analysis dimension --------------------------

    @Column(name = "quality_score")
    private Integer qualityScore;

    @Column(name = "security_score")
    private Integer securityScore;

    @Column(name = "performance_score")
    private Integer performanceScore;

    @Column(name = "maintainability_score")
    private Integer maintainabilityScore;

    @Column(name = "overall_score")
    private Integer overallScore;

    // --- Counters -----------------------------------------------------------

    @Column(name = "files_analyzed")
    @Builder.Default
    private int filesAnalyzed = 0;

    @Column(name = "lines_analyzed")
    @Builder.Default
    private int linesAnalyzed = 0;

    @Column(name = "findings_count")
    @Builder.Default
    private int findingsCount = 0;

    @Column(name = "critical_count")
    @Builder.Default
    private int criticalCount = 0;

    @Column(name = "high_count")
    @Builder.Default
    private int highCount = 0;

    @Column(name = "medium_count")
    @Builder.Default
    private int mediumCount = 0;

    @Column(name = "low_count")
    @Builder.Default
    private int lowCount = 0;

    @Column(name = "info_count")
    @Builder.Default
    private int infoCount = 0;

    @Column(name = "security_findings_count")
    @Builder.Default
    private int securityFindingsCount = 0;

    /** Short human summary of the run, shown at the top of the review page. */
    @Column(columnDefinition = "TEXT")
    private String summary;

    /** Populated only when {@link #status} is {@code FAILED}. */
    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
