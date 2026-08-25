package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * The organisation dashboard in one response (blueprint sections 10 and 12).
 *
 * <p>One request rather than nine. The dashboard shows counters, three breakdowns
 * and two trends at once; as separate endpoints that is nine round trips before the
 * page can render, and nine chances for one of them to fail and leave the page in a
 * half-loaded state. It is all derived from the same scoped queries anyway.
 *
 * <p>Every number is scoped to the caller's organisation. There is no cross-tenant
 * variant of this endpoint, deliberately - an analytics screen is exactly where a
 * missing scope check leaks another customer's data without anyone noticing, because
 * the output is aggregates and aggregates always look plausible.
 *
 * <p>The score fields are nullable and mean "nothing analysed yet". Sending zero
 * instead would put a repository with no reviews at the bottom of a quality ranking
 * next to one that genuinely scores zero, and those are not the same situation.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnalyticsOverviewResponse {

    // --- Headline counters --------------------------------------------------

    private long repositories;
    private long developers;
    private long pullRequests;
    private long openPullRequests;
    private long mergedPullRequests;
    private long reviewsCompleted;
    private long openFindings;
    private long openSecurityFindings;
    private long criticalSecurityFindings;

    // --- Scores -------------------------------------------------------------

    /** Mean of the per-repository overall scores, or null when none has one. */
    private Integer avgOverallScore;

    private Integer avgSecurityScore;

    // --- Breakdowns ---------------------------------------------------------

    private List<CountByLabelResponse> pullRequestsByState;
    private List<CountByLabelResponse> findingsBySeverity;
    private List<CountByLabelResponse> securityFindingsBySeverity;
    private List<TopRuleResponse> topRules;
    private List<VulnerabilityCountResponse> topVulnerabilities;

    // --- Trends -------------------------------------------------------------

    /** One entry per day of {@link #windowDays}, zeros included. */
    private List<TrendPointResponse> pullRequestsOpenedPerDay;

    /** Mean open-to-merge time over the window, in hours. Null with nothing merged. */
    private Double avgMergeTimeHours;

    /** How long an analysis takes, across every completed review. */
    private Double avgAnalysisDurationMs;

    /** The window the trends cover, so the UI can label the axis honestly. */
    private int windowDays;

    private Instant generatedAt;
}
