package com.devflow.dto;

import com.devflow.entity.CodeReview;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.FindingStatus;
import com.devflow.entity.PullRequest;
import com.devflow.entity.Repository;
import com.devflow.entity.ReviewFinding;
import com.devflow.entity.Severity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * One issue, in exactly the shape blueprint section 9 specifies: title,
 * severity, file, line, problem, suggested fix, explanation, confidence.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewFindingResponse {

    private UUID id;
    private String ruleId;
    private FindingCategory category;
    private Severity severity;
    private FindingStatus status;

    private String title;
    /** What is wrong. */
    private String message;
    /** What to do about it. */
    private String suggestion;
    private String codeSnippet;

    private String filePath;
    private Integer startLine;
    private Integer endLine;

    private Integer confidence;
    private Integer estimatedEffortMinutes;

    private String aiExplanation;
    private String aiSuggestedFix;
    private Integer aiConfidence;

    private Instant createdAt;

    /*
     * Where this finding lives. Populated only by fromEntityWithContext, which the
     * single-finding endpoint uses.
     *
     * Left null - and so absent from the JSON, since default-property-inclusion is
     * non_null - on every paged list, because those are always read from inside the
     * pull request that owns them. Repeating the repository name on two hundred rows
     * is payload spent to tell the reader what the page title already says.
     */
    private UUID codeReviewId;
    private UUID pullRequestId;
    private Integer pullRequestNumber;
    private UUID repositoryId;
    private String repositoryFullName;

    public static ReviewFindingResponse fromEntity(ReviewFinding finding) {
        return ReviewFindingResponse.builder()
                .id(finding.getId())
                .ruleId(finding.getRuleId())
                .category(finding.getCategory())
                .severity(finding.getSeverity())
                .status(finding.getStatus())
                .title(finding.getTitle())
                .message(finding.getMessage())
                .suggestion(finding.getSuggestion())
                .codeSnippet(finding.getCodeSnippet())
                .filePath(finding.getFilePath())
                .startLine(finding.getStartLine())
                .endLine(finding.getEndLine())
                .confidence(finding.getConfidence())
                .estimatedEffortMinutes(finding.getEstimatedEffortMinutes())
                .aiExplanation(finding.getAiExplanation())
                .aiSuggestedFix(finding.getAiSuggestedFix())
                .aiConfidence(finding.getAiConfidence())
                .createdAt(finding.getCreatedAt())
                .build();
    }

    /**
     * The same finding, plus enough of its ancestry to be read on its own page.
     *
     * <p>A finding reached by a direct link is an orphan without this: it names a file
     * and a rule, and nothing that says which repository the file is in or offers a way
     * back to the pull request that produced it.
     *
     * <p>Walks {@code finding -> codeReview -> pullRequest -> repository}, so the caller
     * must have those loaded or be inside a transaction. {@code CodeReviewService.finding}
     * is, and is the only caller.
     */
    public static ReviewFindingResponse fromEntityWithContext(ReviewFinding finding) {
        ReviewFindingResponse response = fromEntity(finding);
        CodeReview review = finding.getCodeReview();
        if (review == null) {
            return response;
        }

        response.setCodeReviewId(review.getId());

        PullRequest pullRequest = review.getPullRequest();
        if (pullRequest == null) {
            return response;
        }

        response.setPullRequestId(pullRequest.getId());
        response.setPullRequestNumber(pullRequest.getNumber());

        Repository repository = pullRequest.getRepository();
        if (repository != null) {
            response.setRepositoryId(repository.getId());
            response.setRepositoryFullName(repository.getFullName());
        }
        return response;
    }
}
