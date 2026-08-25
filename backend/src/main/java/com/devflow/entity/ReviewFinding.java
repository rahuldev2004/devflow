package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A single issue the analyser found (blueprint section 14,
 * {@code review_findings}).
 *
 * <p>The {@code ai*} columns hold what blueprint section 9 asks the AI reviewer
 * to produce per issue - explanation, suggested fix and confidence. They live on
 * the finding rather than in a separate table because they are one-to-one with
 * it, and joining a second table to render a list of issues buys nothing.
 * Security issues are richer, so they get their own entity:
 * {@link SecurityFinding}.
 */
@Entity
@Table(name = "review_findings", indexes = {
        @Index(name = "idx_review_findings_review", columnList = "code_review_id"),
        @Index(name = "idx_review_findings_severity", columnList = "severity"),
        @Index(name = "idx_review_findings_category", columnList = "category")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewFinding {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "code_review_id", nullable = false)
    private CodeReview codeReview;

    /** Null for findings about the PR as a whole rather than one file. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pull_request_file_id")
    private PullRequestFile pullRequestFile;

    /** Stable rule identifier, e.g. {@code QUALITY_LONG_METHOD}. Safe to filter on. */
    @Column(name = "rule_id", nullable = false, length = 100)
    private String ruleId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FindingCategory category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Severity severity;

    @Column(nullable = false, length = 300)
    private String title;

    /** What is wrong, in reviewer language. Blueprint section 9 calls this "problem". */
    @Column(columnDefinition = "TEXT")
    private String message;

    /** The concrete change to make. */
    @Column(columnDefinition = "TEXT")
    private String suggestion;

    /** A few lines around the issue, so the UI need not fetch the file. */
    @Column(name = "code_snippet", columnDefinition = "TEXT")
    private String codeSnippet;

    @Column(name = "file_path", length = 1000)
    private String filePath;

    @Column(name = "start_line")
    private Integer startLine;

    @Column(name = "end_line")
    private Integer endLine;

    /** 0-100. Line-based rules are less certain than AST-based ones. */
    @Builder.Default
    private Integer confidence = 100;

    /** Rough time to fix, used to total up "technical debt" on the dashboard. */
    @Column(name = "estimated_effort_minutes")
    private Integer estimatedEffortMinutes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private FindingStatus status = FindingStatus.OPEN;

    // --- AI enrichment (blueprint section 9) --------------------------------

    @Column(name = "ai_explanation", columnDefinition = "TEXT")
    private String aiExplanation;

    @Column(name = "ai_suggested_fix", columnDefinition = "TEXT")
    private String aiSuggestedFix;

    @Column(name = "ai_confidence")
    private Integer aiConfidence;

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
