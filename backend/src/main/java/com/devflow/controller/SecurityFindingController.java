package com.devflow.controller;

import com.devflow.dto.CountByLabelResponse;
import com.devflow.dto.PageResponse;
import com.devflow.dto.SecurityFindingResponse;
import com.devflow.entity.FindingStatus;
import com.devflow.entity.Severity;
import com.devflow.service.SecurityFindingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * The security dashboard (blueprint section 11).
 *
 * <p>Its own resource rather than a branch of {@code /api/reviews}, because a
 * vulnerability outlives the run that found it. "Show me every unresolved SQL injection
 * across our repositories" is not a question about a review, and answering it under a
 * review id would mean picking one arbitrarily.
 *
 * <p>Read-only. Triage happens on {@code PATCH /api/reviews/findings/{findingId}}, which
 * already checks write access to the owning repository - duplicating it here would mean
 * two places that decide who may close a critical finding.
 *
 * <p>No {@code @PreAuthorize}: every role may read this, and which findings they see is
 * decided by repository membership in {@link SecurityFindingService}, not by role. A
 * VIEWER on a repository is meant to see its vulnerabilities; that is most of what a
 * viewer is for.
 */
@RestController
@RequestMapping("/api/security-findings")
@RequiredArgsConstructor
@Tag(name = "Security", description = "Vulnerabilities across every repository the caller can see")
public class SecurityFindingController {

    /** As elsewhere: a caller asking for 10 000 rows is a mistake, not a need. */
    private static final int MAX_PAGE_SIZE = 100;

    private final SecurityFindingService securityFindingService;

    /**
     * The main list.
     *
     * <p>Ordering is fixed at worst-first and is not a parameter. Severity is stored as a
     * string, so any client-supplied sort on it would produce CRITICAL, HIGH, INFO, LOW,
     * MEDIUM - see the note in {@code CodeReviewController}. The explicit ranking lives in
     * the query.
     *
     * <p>Every filter is optional and they combine. {@code status} left out means all of
     * them, not just OPEN: an auditor checking what was dismissed needs
     * {@code ?status=FALSE_POSITIVE} to be answerable.
     */
    @GetMapping
    @Operation(
            summary = "List security findings, worst first",
            description = "Scoped to the repositories the caller can read. Filters combine; all are optional."
    )
    public ResponseEntity<PageResponse<SecurityFindingResponse>> list(
            @RequestParam(required = false) UUID repositoryId,
            @RequestParam(required = false) Severity severity,
            @RequestParam(required = false) FindingStatus status,
            @RequestParam(required = false) String vulnerabilityType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        return ResponseEntity.ok(
                securityFindingService.list(repositoryId, severity, status, vulnerabilityType, pageable));
    }

    @GetMapping("/summary")
    @Operation(
            summary = "Open findings per severity",
            description = "Counted over the same repositories the list endpoint returns, so the totals agree with it."
    )
    public ResponseEntity<List<CountByLabelResponse>> summary() {
        return ResponseEntity.ok(securityFindingService.severityBreakdown());
    }

    @GetMapping("/vulnerability-types")
    @Operation(
            summary = "Vulnerability classes present, for the filter dropdown",
            description = "Only classes that actually occur, so the filter never offers an option that returns nothing."
    )
    public ResponseEntity<List<String>> vulnerabilityTypes() {
        return ResponseEntity.ok(securityFindingService.vulnerabilityTypes());
    }
}
