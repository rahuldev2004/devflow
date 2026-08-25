package com.devflow.entity;

import com.devflow.entity.converter.StringListConverter;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The AI reviewer's pull-request-level verdict (blueprint section 14,
 * {@code ai_reviews}).
 *
 * <p>Per-issue AI text lives on {@link ReviewFinding}; this entity is the
 * summary a reviewer reads first. The token and latency columns are kept so the
 * cost of a real LLM run is visible rather than guessed at - they stay null in
 * heuristic mode.
 */
@Entity
@Table(name = "ai_reviews", indexes = {
        @Index(name = "idx_ai_reviews_code_review", columnList = "code_review_id"),
        @Index(name = "idx_ai_reviews_pull_request", columnList = "pull_request_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiReview {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "code_review_id", nullable = false)
    private CodeReview codeReview;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pull_request_id", nullable = false)
    private PullRequest pullRequest;

    /** {@code heuristic} in demo mode, otherwise the provider name. */
    @Column(nullable = false, length = 50)
    private String provider;

    /** Null in heuristic mode - there is no model. */
    @Column(length = 100)
    private String model;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private AiVerdict verdict = AiVerdict.COMMENT;

    /** 0-100 - how sure the reviewer is about its own verdict. */
    @Builder.Default
    private Integer confidence = 70;

    /** What the PR does well. Stored as a JSON array in a TEXT column. */
    @Convert(converter = StringListConverter.class)
    @Column(columnDefinition = "TEXT")
    @Builder.Default
    private List<String> strengths = new ArrayList<>();

    @Convert(converter = StringListConverter.class)
    @Column(columnDefinition = "TEXT")
    @Builder.Default
    private List<String> concerns = new ArrayList<>();

    @Convert(converter = StringListConverter.class)
    @Column(columnDefinition = "TEXT")
    @Builder.Default
    private List<String> recommendations = new ArrayList<>();

    // --- Cost and latency, populated only for real model calls --------------

    @Column(name = "prompt_tokens")
    private Integer promptTokens;

    @Column(name = "completion_tokens")
    private Integer completionTokens;

    @Column(name = "latency_ms")
    private Long latencyMs;

    /** Untouched provider response, kept for debugging a bad review. */
    @Column(name = "raw_response", columnDefinition = "TEXT")
    private String rawResponse;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }
}
