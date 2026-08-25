package com.devflow.dto;

import com.devflow.entity.AnalysisStatus;
import com.devflow.entity.PullRequest;
import com.devflow.entity.PullRequestState;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * A pull request for the PR list and PR detail screens.
 *
 * <p>{@code fromEntity} reads {@code repository.fullName}, which is a lazy
 * association - call it from a transactional service, or query with a fetch
 * join. {@code spring.jpa.open-in-view} is deliberately off, so a lazy load in
 * the controller layer fails loudly instead of silently issuing extra queries.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PullRequestResponse {

    private UUID id;
    private UUID repositoryId;
    private String repositoryFullName;

    private int number;
    private String title;
    private String description;
    private PullRequestState state;
    private String htmlUrl;

    private String authorLogin;
    private String authorAvatarUrl;

    private String headBranch;
    private String baseBranch;
    private String headSha;

    private int additions;
    private int deletions;
    private int changedFilesCount;
    private int commitsCount;

    private AnalysisStatus analysisStatus;
    private Integer qualityScore;
    private Integer securityScore;
    private Integer overallScore;
    private Integer riskScore;

    private int findingsCount;
    private int criticalFindingsCount;
    private int highFindingsCount;

    private Instant openedAt;
    private Instant mergedAt;
    private Instant closedAt;
    private Instant lastAnalyzedAt;
    private Instant updatedAt;

    public static PullRequestResponse fromEntity(PullRequest pr) {
        return PullRequestResponse.builder()
                .id(pr.getId())
                .repositoryId(pr.getRepository().getId())
                .repositoryFullName(pr.getRepository().getFullName())
                .number(pr.getNumber())
                .title(pr.getTitle())
                .description(pr.getDescription())
                .state(pr.getState())
                .htmlUrl(pr.getHtmlUrl())
                .authorLogin(pr.getAuthorLogin())
                .authorAvatarUrl(pr.getAuthorAvatarUrl())
                .headBranch(pr.getHeadBranch())
                .baseBranch(pr.getBaseBranch())
                .headSha(pr.getHeadSha())
                .additions(pr.getAdditions())
                .deletions(pr.getDeletions())
                .changedFilesCount(pr.getChangedFilesCount())
                .commitsCount(pr.getCommitsCount())
                .analysisStatus(pr.getAnalysisStatus())
                .qualityScore(pr.getQualityScore())
                .securityScore(pr.getSecurityScore())
                .overallScore(pr.getOverallScore())
                .riskScore(pr.getRiskScore())
                .findingsCount(pr.getFindingsCount())
                .criticalFindingsCount(pr.getCriticalFindingsCount())
                .highFindingsCount(pr.getHighFindingsCount())
                .openedAt(pr.getOpenedAt())
                .mergedAt(pr.getMergedAt())
                .closedAt(pr.getClosedAt())
                .lastAnalyzedAt(pr.getLastAnalyzedAt())
                .updatedAt(pr.getUpdatedAt())
                .build();
    }

    /** List rows do not need the body, which can be thousands of characters. */
    public static PullRequestResponse summaryFromEntity(PullRequest pr) {
        PullRequestResponse response = fromEntity(pr);
        response.setDescription(null);
        return response;
    }
}
