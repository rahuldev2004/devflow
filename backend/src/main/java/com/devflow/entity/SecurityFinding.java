package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A security vulnerability (blueprint section 14, {@code security_findings}).
 *
 * <p>Kept apart from {@link ReviewFinding} because security issues carry
 * classification data nothing else needs - CWE, OWASP category, CVSS - and
 * because the security dashboard queries them per repository, independently of
 * any single review. {@link #repository} is denormalised for exactly that query.
 */
@Entity
@Table(name = "security_findings", indexes = {
        @Index(name = "idx_security_findings_review", columnList = "code_review_id"),
        @Index(name = "idx_security_findings_repository", columnList = "repository_id"),
        @Index(name = "idx_security_findings_severity", columnList = "severity"),
        @Index(name = "idx_security_findings_status", columnList = "status")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SecurityFinding {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "code_review_id", nullable = false)
    private CodeReview codeReview;

    /**
     * Denormalised from the review's pull request so the repository security page
     * is a single indexed query instead of a three-table join.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    private Repository repository;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pull_request_file_id")
    private PullRequestFile pullRequestFile;

    @Column(name = "rule_id", nullable = false, length = 100)
    private String ruleId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Severity severity;

    /** Human-readable class of issue, e.g. {@code SQL Injection}. */
    @Column(name = "vulnerability_type", nullable = false, length = 150)
    private String vulnerabilityType;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    /** How to fix it - the security equivalent of a suggestion. */
    @Column(columnDefinition = "TEXT")
    private String remediation;

    /** e.g. {@code CWE-89}. Lets findings be cross-referenced against public data. */
    @Column(name = "cwe_id", length = 20)
    private String cweId;

    /** e.g. {@code A03:2021 - Injection}. */
    @Column(name = "owasp_category", length = 100)
    private String owaspCategory;

    /** 0.0-10.0 CVSS v3 base score, when the rule can estimate one. */
    @Column(name = "cvss_score")
    private Double cvssScore;

    @Column(name = "file_path", length = 1000)
    private String filePath;

    @Column(name = "start_line")
    private Integer startLine;

    @Column(name = "end_line")
    private Integer endLine;

    @Column(name = "code_snippet", columnDefinition = "TEXT")
    private String codeSnippet;

    /**
     * 0-100. Secret detection in particular produces false positives - a test
     * fixture password looks exactly like a real one - so the UI surfaces this
     * rather than presenting every hit as certain.
     */
    @Builder.Default
    private Integer confidence = 80;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private FindingStatus status = FindingStatus.OPEN;

    @Column(name = "ai_explanation", columnDefinition = "TEXT")
    private String aiExplanation;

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
