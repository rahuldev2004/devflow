package com.devflow.dto;

import com.devflow.entity.Language;
import com.devflow.entity.Repository;
import com.devflow.entity.RepositoryVisibility;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * A connected repository as the dashboard and repository list need it.
 *
 * <p>Only fields on the repository row itself are exposed - no lazy association
 * is touched, so this maps safely outside a transaction.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RepositoryResponse {

    private UUID id;
    private String name;
    private String fullName;
    private String owner;
    private String description;
    private String htmlUrl;
    private String defaultBranch;
    private Language primaryLanguage;
    private RepositoryVisibility visibility;

    private int starsCount;
    private int forksCount;
    private int openIssuesCount;

    private boolean analysisEnabled;
    private boolean webhookConnected;

    private Integer codeQualityScore;
    private Integer securityScore;
    private Integer performanceScore;
    private Integer maintainabilityScore;
    private Integer overallScore;

    private int totalPullRequests;
    private int openPullRequests;
    private int totalFindings;
    private int openSecurityFindings;

    private Instant lastAnalyzedAt;
    private Instant lastSyncedAt;
    private Instant createdAt;

    public static RepositoryResponse fromEntity(Repository repository) {
        return RepositoryResponse.builder()
                .id(repository.getId())
                .name(repository.getName())
                .fullName(repository.getFullName())
                .owner(repository.getOwner())
                .description(repository.getDescription())
                .htmlUrl(repository.getHtmlUrl())
                .defaultBranch(repository.getDefaultBranch())
                .primaryLanguage(repository.getPrimaryLanguage())
                .visibility(repository.getVisibility())
                .starsCount(repository.getStarsCount())
                .forksCount(repository.getForksCount())
                .openIssuesCount(repository.getOpenIssuesCount())
                .analysisEnabled(repository.isAnalysisEnabled())
                // The webhook id itself is an implementation detail; the UI only
                // needs to know whether live updates are wired up.
                .webhookConnected(repository.getWebhookId() != null)
                .codeQualityScore(repository.getCodeQualityScore())
                .securityScore(repository.getSecurityScore())
                .performanceScore(repository.getPerformanceScore())
                .maintainabilityScore(repository.getMaintainabilityScore())
                .overallScore(repository.getOverallScore())
                .totalPullRequests(repository.getTotalPullRequests())
                .openPullRequests(repository.getOpenPullRequests())
                .totalFindings(repository.getTotalFindings())
                .openSecurityFindings(repository.getOpenSecurityFindings())
                .lastAnalyzedAt(repository.getLastAnalyzedAt())
                .lastSyncedAt(repository.getLastSyncedAt())
                .createdAt(repository.getCreatedAt())
                .build();
    }
}
