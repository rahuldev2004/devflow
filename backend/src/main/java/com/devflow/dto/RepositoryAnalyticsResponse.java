package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One repository's analytics: the score trend, the open work, and the current
 * dimension scores (blueprint section 12).
 *
 * <p>{@link #scoreHistory} is the reason this endpoint is separate from
 * {@code GET /api/repositories/{id}}. That one returns the repository's current
 * state and is fetched on every navigation; this one walks every completed review
 * the repository has ever had, which is a query that grows without bound and should
 * only run when somebody opens the analytics tab.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RepositoryAnalyticsResponse {

    private UUID repositoryId;
    private String fullName;

    // --- Current scores, as of the last analysis ----------------------------

    private Integer overallScore;
    private Integer qualityScore;
    private Integer securityScore;
    private Integer performanceScore;
    private Integer maintainabilityScore;

    // --- Volume -------------------------------------------------------------

    private long pullRequests;
    private long openPullRequests;
    private long reviewsCompleted;
    private long openFindings;
    private long openSecurityFindings;
    private long criticalSecurityFindings;

    /** Mean overall score across this repository's analysed pull requests. */
    private Double avgPullRequestScore;

    /**
     * Summed {@code estimatedEffortMinutes} of the open findings.
     *
     * <p>An estimate of an estimate, and labelled as such in the UI. It is here
     * because "142 open findings" does not tell a lead whether that is an afternoon
     * or a quarter, and that is the question they are actually asking.
     */
    private long openEffortMinutes;

    private List<CountByLabelResponse> findingsByCategory;

    /** Every completed review, oldest first - the quality-over-time line. */
    private List<ScorePointResponse> scoreHistory;

    private Instant lastAnalyzedAt;
    private Instant generatedAt;
}
