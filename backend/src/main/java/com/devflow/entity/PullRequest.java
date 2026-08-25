package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A pull request being tracked by DevFlow (blueprint section 14,
 * {@code pull_requests}).
 *
 * <p>Author details are stored twice on purpose: {@link #author} links to a
 * DevFlow user when one exists, while {@link #authorLogin} and
 * {@link #authorAvatarUrl} always hold what GitHub reported. Outside
 * contributors have no DevFlow account, and the UI still has to show who wrote
 * the PR.
 */
@Entity
@Table(name = "pull_requests", uniqueConstraints = {
        @UniqueConstraint(name = "uk_pull_requests_repo_number",
                columnNames = {"repository_id", "number"})
}, indexes = {
        @Index(name = "idx_pull_requests_repository", columnList = "repository_id"),
        @Index(name = "idx_pull_requests_state", columnList = "state"),
        @Index(name = "idx_pull_requests_author", columnList = "author_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PullRequest {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    private Repository repository;

    /** The {@code #42} a developer sees on GitHub. Unique per repository, not globally. */
    @Column(nullable = false)
    private int number;

    @Column(name = "github_id")
    private String githubId;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private PullRequestState state = PullRequestState.OPEN;

    // --- Author --------------------------------------------------------------

    /** Null for contributors who have no DevFlow account. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id")
    private User author;

    @Column(name = "author_login", nullable = false)
    private String authorLogin;

    @Column(name = "author_avatar_url")
    private String authorAvatarUrl;

    // --- Branches ------------------------------------------------------------

    @Column(name = "head_branch", nullable = false)
    private String headBranch;

    @Column(name = "base_branch", nullable = false)
    @Builder.Default
    private String baseBranch = "main";

    /** Commit the analysis actually ran against. */
    @Column(name = "head_sha", length = 40)
    private String headSha;

    // --- Size ----------------------------------------------------------------

    @Builder.Default
    private int additions = 0;

    @Builder.Default
    private int deletions = 0;

    @Column(name = "changed_files_count")
    @Builder.Default
    private int changedFilesCount = 0;

    @Column(name = "commits_count")
    @Builder.Default
    private int commitsCount = 0;

    @Column(name = "html_url")
    private String htmlUrl;

    // --- Latest analysis result ---------------------------------------------

    @Enumerated(EnumType.STRING)
    @Column(name = "analysis_status", nullable = false)
    @Builder.Default
    private AnalysisStatus analysisStatus = AnalysisStatus.PENDING;

    @Column(name = "quality_score")
    private Integer qualityScore;

    @Column(name = "security_score")
    private Integer securityScore;

    @Column(name = "overall_score")
    private Integer overallScore;

    /**
     * 0-100, higher is riskier. Combines the inverse of the scores with the size
     * of the diff, so a large clean PR still gets flagged for a careful read.
     */
    @Column(name = "risk_score")
    private Integer riskScore;

    @Column(name = "findings_count")
    @Builder.Default
    private int findingsCount = 0;

    @Column(name = "critical_findings_count")
    @Builder.Default
    private int criticalFindingsCount = 0;

    @Column(name = "high_findings_count")
    @Builder.Default
    private int highFindingsCount = 0;

    @Column(name = "last_analyzed_at")
    private Instant lastAnalyzedAt;

    // --- Lifecycle timestamps from GitHub -----------------------------------

    @Column(name = "opened_at")
    private Instant openedAt;

    /** First time anyone reviewed it - the input to review-turnaround metrics. */
    @Column(name = "first_reviewed_at")
    private Instant firstReviewedAt;

    @Column(name = "merged_at")
    private Instant mergedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        if (this.openedAt == null) {
            this.openedAt = this.createdAt;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
