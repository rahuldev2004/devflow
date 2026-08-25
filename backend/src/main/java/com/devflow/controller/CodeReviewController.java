package com.devflow.controller;

import com.devflow.audit.Audited;
import com.devflow.dto.CodeReviewResponse;
import com.devflow.dto.PageResponse;
import com.devflow.dto.ReviewFindingResponse;
import com.devflow.dto.SecurityFindingResponse;
import com.devflow.dto.UpdateFindingStatusRequest;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.devflow.service.CodeReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Analysis results (blueprint sections 10 and 16).
 *
 * <p>Read-only apart from one endpoint: a review is the analyser's output, and the only
 * thing a person changes about it is their own verdict on a finding.
 *
 * <p>Queueing an analysis lives on {@code POST /api/pull-requests/{id}/analyze} instead
 * of here, because the caller has a pull request in hand and no review id yet - there is
 * nothing under {@code /api/reviews} to address until the run has produced one.
 *
 * <p>Types are imported explicitly rather than with the {@code annotation.*} wildcard the
 * older controllers use. The static verifier in {@code .tools/} skips type checking for
 * any file with an external wildcard import, and being checked is worth more than
 * matching the older style.
 */
@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
@Tag(name = "Code reviews", description = "Analysis results, findings and their triage status")
public class CodeReviewController {

    /** Cap on {@code size}: a caller asking for 10 000 rows is a mistake, not a need. */
    private static final int MAX_PAGE_SIZE = 100;

    /**
     * Default order for a page of findings.
     *
     * <p>Not severity, deliberately. {@code severity} is persisted as a string, so
     * ordering by it in SQL gives CRITICAL, HIGH, INFO, LOW, MEDIUM - with INFO above
     * LOW, which looks like a bug to anyone reading the list. Worst-first ordering needs
     * the explicit ranking in {@code ReviewFindingRepository}, and that is what the
     * review detail endpoint returns. Paging is for scanning a large review by location.
     */
    private static final Sort BY_LOCATION = Sort.by(Sort.Order.asc("filePath"), Sort.Order.asc("startLine"));

    private final CodeReviewService codeReviewService;

    @GetMapping("/{id}")
    @Operation(
            summary = "Get one analysis run with all of its findings",
            description = "Findings come back worst-first. Use /findings for a filtered, paged view of a large review."
    )
    public ResponseEntity<CodeReviewResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(codeReviewService.get(id));
    }

    @GetMapping("/{id}/findings")
    @Operation(summary = "Page through the findings of one run, optionally filtered")
    public ResponseEntity<PageResponse<ReviewFindingResponse>> findings(
            @PathVariable UUID id,
            @RequestParam(required = false) FindingCategory category,
            @RequestParam(required = false) Severity severity,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE), BY_LOCATION);
        return ResponseEntity.ok(codeReviewService.findings(id, category, severity, pageable));
    }

    @GetMapping("/{id}/security-findings")
    @Operation(summary = "Security findings of one run, with their CWE and OWASP classification")
    public ResponseEntity<List<SecurityFindingResponse>> securityFindings(@PathVariable UUID id) {
        return ResponseEntity.ok(codeReviewService.securityFindings(id));
    }

    /**
     * What the pull request page opens with.
     *
     * <p>404 when the pull request has never been analysed, which the UI shows as "not
     * analysed yet" alongside the Analyze button - a null-bodied 200 would leave it
     * unable to tell that apart from an empty review.
     */
    @GetMapping("/pull-requests/{pullRequestId}/latest")
    @Operation(summary = "The most recent finished run for a pull request, with its findings")
    public ResponseEntity<CodeReviewResponse> latest(@PathVariable UUID pullRequestId) {
        return ResponseEntity.ok(codeReviewService.latestForPullRequest(pullRequestId));
    }

    @GetMapping("/pull-requests/{pullRequestId}")
    @Operation(
            summary = "Every run for a pull request, newest first",
            description = "Scores and counters only, no findings - this is what the quality-over-time sparkline is drawn from."
    )
    public ResponseEntity<List<CodeReviewResponse>> history(@PathVariable UUID pullRequestId) {
        return ResponseEntity.ok(codeReviewService.historyForPullRequest(pullRequestId));
    }

    @GetMapping
    @Operation(summary = "Page through every run in one repository")
    public ResponseEntity<PageResponse<CodeReviewResponse>> listForRepository(
            @RequestParam UUID repositoryId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE),
                Sort.by(Sort.Order.desc("createdAt")));
        return ResponseEntity.ok(codeReviewService.listForRepository(repositoryId, pageable));
    }

    /**
     * One finding on its own, for the page a link from anywhere lands on.
     *
     * <p>Unlike the paged list this carries the pull request and repository the finding
     * belongs to, because a reader arriving from a bookmark has no other way to know.
     * Readable by everyone with access to the change - only the triage below is gated.
     */
    @GetMapping("/findings/{findingId}")
    @Operation(
            summary = "Read one review finding",
            description = "Includes the owning review, pull request and repository, which the paged list omits."
    )
    public ResponseEntity<ReviewFindingResponse> finding(@PathVariable UUID findingId) {
        return ResponseEntity.ok(codeReviewService.finding(findingId));
    }

    /**
     * Triage: acknowledge a finding, resolve it, or call it a false positive.
     *
     * <p>VIEWER is excluded. This changes what every other member of the repository sees,
     * and read-only access should not be a way to empty the security dashboard.
     */
    @PatchMapping("/findings/{findingId}")
    @Operation(
            summary = "Set the triage status of a finding",
            description = "Does not change the run's counters - those record what the analyser found on that commit."
    )
    @PreAuthorize("hasAnyRole('ADMIN', 'DEVELOPER')")
    @Audited(action = "FINDING_TRIAGED", entityType = "ReviewFinding",
            description = "Changed the triage status of a review finding")
    public ResponseEntity<ReviewFindingResponse> updateFindingStatus(
            @PathVariable UUID findingId,
            @Valid @RequestBody UpdateFindingStatusRequest request
    ) {
        return ResponseEntity.ok(codeReviewService.updateFindingStatus(findingId, request.getStatus()));
    }
}
