package com.devflow.dto;

import com.devflow.entity.AnalysisStatus;
import com.devflow.entity.CodeReview;
import com.devflow.entity.ReviewTrigger;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One analysis run, with its scores and counters.
 *
 * <p>{@link #findings}, {@link #securityFindings} and {@link #aiReview} are
 * filled in by the service for the review detail endpoint and left null in list
 * responses.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CodeReviewResponse {

    private UUID id;
    private UUID pullRequestId;
    private int pullRequestNumber;

    private AnalysisStatus status;
    private ReviewTrigger triggerSource;
    private String triggeredByName;

    private Integer qualityScore;
    private Integer securityScore;
    private Integer performanceScore;
    private Integer maintainabilityScore;
    private Integer overallScore;

    private int filesAnalyzed;
    private int linesAnalyzed;
    private int findingsCount;
    private int criticalCount;
    private int highCount;
    private int mediumCount;
    private int lowCount;
    private int infoCount;
    private int securityFindingsCount;

    private String summary;
    private String errorMessage;
    private Long durationMs;

    private Instant startedAt;
    private Instant completedAt;
    private Instant createdAt;

    private List<ReviewFindingResponse> findings;
    private List<SecurityFindingResponse> securityFindings;
    private AiReviewResponse aiReview;

    public static CodeReviewResponse fromEntity(CodeReview review) {
        return CodeReviewResponse.builder()
                .id(review.getId())
                .pullRequestId(review.getPullRequest().getId())
                .pullRequestNumber(review.getPullRequest().getNumber())
                .status(review.getStatus())
                .triggerSource(review.getTriggerSource())
                .triggeredByName(review.getTriggeredBy() == null ? null : review.getTriggeredBy().getName())
                .qualityScore(review.getQualityScore())
                .securityScore(review.getSecurityScore())
                .performanceScore(review.getPerformanceScore())
                .maintainabilityScore(review.getMaintainabilityScore())
                .overallScore(review.getOverallScore())
                .filesAnalyzed(review.getFilesAnalyzed())
                .linesAnalyzed(review.getLinesAnalyzed())
                .findingsCount(review.getFindingsCount())
                .criticalCount(review.getCriticalCount())
                .highCount(review.getHighCount())
                .mediumCount(review.getMediumCount())
                .lowCount(review.getLowCount())
                .infoCount(review.getInfoCount())
                .securityFindingsCount(review.getSecurityFindingsCount())
                .summary(review.getSummary())
                .errorMessage(review.getErrorMessage())
                .durationMs(review.getDurationMs())
                .startedAt(review.getStartedAt())
                .completedAt(review.getCompletedAt())
                .createdAt(review.getCreatedAt())
                .build();
    }
}
