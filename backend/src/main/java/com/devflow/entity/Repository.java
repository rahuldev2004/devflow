package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A GitHub repository connected to DevFlow (blueprint section 14,
 * {@code repositories}).
 *
 * <p>The four score columns and the counter columns are cached rollups of the
 * latest analysis. They are denormalised on purpose: the dashboard lists every
 * repository at once, and recomputing scores from {@code review_findings} on
 * each page load would mean a fan-out of aggregate queries per row.
 */
@Entity
@Table(name = "repositories", uniqueConstraints = {
        @UniqueConstraint(name = "uk_repositories_full_name", columnNames = "full_name")
}, indexes = {
        @Index(name = "idx_repositories_organization", columnList = "organization_id"),
        @Index(name = "idx_repositories_github_id", columnList = "github_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Repository {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id")
    private Organization organization;

    /** Short name, e.g. {@code payments-api}. */
    @Column(nullable = false)
    private String name;

    /** {@code owner/name}, the form GitHub webhooks use to identify a repo. */
    @Column(name = "full_name", nullable = false, unique = true)
    private String fullName;

    /** Owning GitHub user or organisation, e.g. {@code acme}. */
    @Column(nullable = false)
    private String owner;

    @Column(columnDefinition = "TEXT")
    private String description;

    /** GitHub's numeric id, as a string - it does not fit an int for new repos. */
    @Column(name = "github_id")
    private String githubId;

    @Column(name = "html_url")
    private String htmlUrl;

    @Column(name = "clone_url")
    private String cloneUrl;

    @Column(name = "default_branch")
    @Builder.Default
    private String defaultBranch = "main";

    @Enumerated(EnumType.STRING)
    @Column(name = "primary_language")
    @Builder.Default
    private Language primaryLanguage = Language.OTHER;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private RepositoryVisibility visibility = RepositoryVisibility.PUBLIC;

    @Column(name = "stars_count")
    @Builder.Default
    private int starsCount = 0;

    @Column(name = "forks_count")
    @Builder.Default
    private int forksCount = 0;

    @Column(name = "open_issues_count")
    @Builder.Default
    private int openIssuesCount = 0;

    /** Id of the webhook DevFlow registered on GitHub, so it can be removed again. */
    @Column(name = "webhook_id")
    private String webhookId;

    /** False disables analysis without disconnecting the repository. */
    @Column(name = "analysis_enabled", nullable = false)
    @Builder.Default
    private boolean analysisEnabled = true;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "connected_by")
    private User connectedBy;

    // --- Cached analysis rollups (null until the first review completes) -----

    @Column(name = "code_quality_score")
    private Integer codeQualityScore;

    @Column(name = "security_score")
    private Integer securityScore;

    @Column(name = "performance_score")
    private Integer performanceScore;

    @Column(name = "maintainability_score")
    private Integer maintainabilityScore;

    @Column(name = "overall_score")
    private Integer overallScore;

    @Column(name = "total_pull_requests")
    @Builder.Default
    private int totalPullRequests = 0;

    @Column(name = "open_pull_requests")
    @Builder.Default
    private int openPullRequests = 0;

    @Column(name = "total_findings")
    @Builder.Default
    private int totalFindings = 0;

    @Column(name = "open_security_findings")
    @Builder.Default
    private int openSecurityFindings = 0;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "last_analyzed_at")
    private Instant lastAnalyzedAt;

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
