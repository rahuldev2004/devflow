package com.devflow.dto;

import com.devflow.entity.FindingStatus;
import com.devflow.entity.SecurityFinding;
import com.devflow.entity.Severity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** A security vulnerability, with its CWE/OWASP classification. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SecurityFindingResponse {

    private UUID id;
    private String ruleId;
    private Severity severity;
    private FindingStatus status;

    private String vulnerabilityType;
    private String title;
    private String description;
    private String remediation;

    private String cweId;
    private String owaspCategory;
    private Double cvssScore;

    private String filePath;
    private Integer startLine;
    private Integer endLine;
    private String codeSnippet;

    private Integer confidence;
    private String aiExplanation;

    private UUID repositoryId;
    private String repositoryFullName;
    private UUID pullRequestId;
    private Integer pullRequestNumber;

    private Instant createdAt;

    /** Safe outside a transaction - reads nothing lazy. */
    public static SecurityFindingResponse fromEntity(SecurityFinding finding) {
        return SecurityFindingResponse.builder()
                .id(finding.getId())
                .ruleId(finding.getRuleId())
                .severity(finding.getSeverity())
                .status(finding.getStatus())
                .vulnerabilityType(finding.getVulnerabilityType())
                .title(finding.getTitle())
                .description(finding.getDescription())
                .remediation(finding.getRemediation())
                .cweId(finding.getCweId())
                .owaspCategory(finding.getOwaspCategory())
                .cvssScore(finding.getCvssScore())
                .filePath(finding.getFilePath())
                .startLine(finding.getStartLine())
                .endLine(finding.getEndLine())
                .codeSnippet(finding.getCodeSnippet())
                .confidence(finding.getConfidence())
                .aiExplanation(finding.getAiExplanation())
                .createdAt(finding.getCreatedAt())
                .build();
    }

    /**
     * Adds repository and PR context for the organisation-wide security page,
     * where a finding has to say where it came from. Touches lazy associations,
     * so call it from a transactional service.
     */
    public static SecurityFindingResponse withContext(SecurityFinding finding) {
        SecurityFindingResponse response = fromEntity(finding);
        response.setRepositoryId(finding.getRepository().getId());
        response.setRepositoryFullName(finding.getRepository().getFullName());
        response.setPullRequestId(finding.getCodeReview().getPullRequest().getId());
        response.setPullRequestNumber(finding.getCodeReview().getPullRequest().getNumber());
        return response;
    }
}
