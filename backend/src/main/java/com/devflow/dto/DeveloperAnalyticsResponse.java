package com.devflow.dto;

import com.devflow.entity.MetricPeriod;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One developer's history, window by window, with the totals across them
 * (blueprint section 12).
 *
 * <p>Read from {@code developer_metrics} rather than computed here. The rollup owns
 * the arithmetic; this endpoint owns the presentation. That split is what keeps the
 * developer page fast and, more importantly, keeps two definitions of
 * "pull requests merged" from existing.
 *
 * <p>{@link #windows} is empty for a developer the rollup has not covered yet - a
 * new hire, or a fresh install before the first scheduled run. Empty is the correct
 * answer and the UI says so; it is not an error.
 *
 * <p>The totals are sums of the windows, not independent queries, so a chart drawn
 * from {@link #windows} always adds up to the number printed above it.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeveloperAnalyticsResponse {

    private UUID userId;
    private String userName;
    private String email;
    private String avatarUrl;

    private MetricPeriod periodType;
    private LocalDate from;
    private LocalDate to;

    private List<DeveloperMetricResponse> windows;

    // --- Totals across the windows above ------------------------------------

    private int pullRequestsOpened;
    private int pullRequestsMerged;
    private int pullRequestsReviewed;
    private int linesAdded;
    private int linesDeleted;
    private int commitsCount;
    private int findingsIntroduced;
    private int findingsResolved;
    private int criticalFindings;
    private int securityFindings;

    /** Mean over the windows that have a score, ignoring the ones that do not. */
    private Double avgQualityScore;

    private Double avgSecurityScore;
    private Double avgMergeTimeHours;
    private Integer avgProductivityScore;

    private Instant generatedAt;
}
