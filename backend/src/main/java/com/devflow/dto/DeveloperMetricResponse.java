package com.devflow.dto;

import com.devflow.entity.DeveloperMetric;
import com.devflow.entity.MetricPeriod;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One developer's numbers for one time window.
 *
 * <p>Reads the lazy {@code user} association, so call it from a transactional
 * service or use the fetch-joined query.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeveloperMetricResponse {

    private UUID id;
    private UUID userId;
    private String userName;
    private String avatarUrl;

    private MetricPeriod periodType;
    private LocalDate periodStart;
    private LocalDate periodEnd;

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

    private Double avgQualityScore;
    private Double avgSecurityScore;
    private Double avgMergeTimeHours;
    private Double avgReviewTurnaroundHours;

    private Integer productivityScore;

    public static DeveloperMetricResponse fromEntity(DeveloperMetric metric) {
        return DeveloperMetricResponse.builder()
                .id(metric.getId())
                .userId(metric.getUser().getId())
                .userName(metric.getUser().getName())
                .avatarUrl(metric.getUser().getAvatarUrl())
                .periodType(metric.getPeriodType())
                .periodStart(metric.getPeriodStart())
                .periodEnd(metric.getPeriodEnd())
                .pullRequestsOpened(metric.getPullRequestsOpened())
                .pullRequestsMerged(metric.getPullRequestsMerged())
                .pullRequestsReviewed(metric.getPullRequestsReviewed())
                .linesAdded(metric.getLinesAdded())
                .linesDeleted(metric.getLinesDeleted())
                .commitsCount(metric.getCommitsCount())
                .findingsIntroduced(metric.getFindingsIntroduced())
                .findingsResolved(metric.getFindingsResolved())
                .criticalFindings(metric.getCriticalFindings())
                .securityFindings(metric.getSecurityFindings())
                .avgQualityScore(metric.getAvgQualityScore())
                .avgSecurityScore(metric.getAvgSecurityScore())
                .avgMergeTimeHours(metric.getAvgMergeTimeHours())
                .avgReviewTurnaroundHours(metric.getAvgReviewTurnaroundHours())
                .productivityScore(metric.getProductivityScore())
                .build();
    }
}
