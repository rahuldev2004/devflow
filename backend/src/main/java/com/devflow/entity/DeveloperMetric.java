package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Pre-aggregated per-developer statistics for one time window (blueprint
 * section 14, {@code developer_metrics}).
 *
 * <p>Written by a scheduled rollup rather than computed on request: the team and
 * analytics pages ask for months of history across every developer, and doing
 * that live would mean scanning every pull request and finding on each page
 * load.
 *
 * <p>A null {@link #repository} means "all repositories" for that developer.
 * Note that SQL treats nulls as distinct in unique constraints, so the
 * organisation-wide rows are not protected from duplication by the database -
 * the rollup job upserts them by explicit lookup instead.
 */
@Entity
@Table(name = "developer_metrics", uniqueConstraints = {
        @UniqueConstraint(name = "uk_developer_metrics_window",
                columnNames = {"user_id", "repository_id", "period_type", "period_start"})
}, indexes = {
        @Index(name = "idx_developer_metrics_user", columnList = "user_id"),
        @Index(name = "idx_developer_metrics_period", columnList = "period_start")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DeveloperMetric {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Null aggregates across every repository the user contributed to. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "repository_id")
    private Repository repository;

    @Enumerated(EnumType.STRING)
    @Column(name = "period_type", nullable = false)
    @Builder.Default
    private MetricPeriod periodType = MetricPeriod.WEEKLY;

    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;

    // --- Throughput ---------------------------------------------------------

    @Column(name = "pull_requests_opened")
    @Builder.Default
    private int pullRequestsOpened = 0;

    @Column(name = "pull_requests_merged")
    @Builder.Default
    private int pullRequestsMerged = 0;

    @Column(name = "pull_requests_reviewed")
    @Builder.Default
    private int pullRequestsReviewed = 0;

    @Column(name = "lines_added")
    @Builder.Default
    private int linesAdded = 0;

    @Column(name = "lines_deleted")
    @Builder.Default
    private int linesDeleted = 0;

    @Column(name = "commits_count")
    @Builder.Default
    private int commitsCount = 0;

    // --- Quality ------------------------------------------------------------

    @Column(name = "findings_introduced")
    @Builder.Default
    private int findingsIntroduced = 0;

    @Column(name = "findings_resolved")
    @Builder.Default
    private int findingsResolved = 0;

    @Column(name = "critical_findings")
    @Builder.Default
    private int criticalFindings = 0;

    @Column(name = "security_findings")
    @Builder.Default
    private int securityFindings = 0;

    @Column(name = "avg_quality_score")
    private Double avgQualityScore;

    @Column(name = "avg_security_score")
    private Double avgSecurityScore;

    // --- Speed --------------------------------------------------------------

    @Column(name = "avg_merge_time_hours")
    private Double avgMergeTimeHours;

    @Column(name = "avg_review_turnaround_hours")
    private Double avgReviewTurnaroundHours;

    /**
     * 0-100 composite of throughput and quality. Explicitly not a performance
     * ranking - it is there to show trend, and the UI labels it as such.
     */
    @Column(name = "productivity_score")
    private Integer productivityScore;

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
