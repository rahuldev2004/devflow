package com.devflow.controller;

import com.devflow.audit.Audited;
import com.devflow.dto.AnalysisQueuedResponse;
import com.devflow.dto.PageResponse;
import com.devflow.dto.PullRequestFileResponse;
import com.devflow.dto.PullRequestResponse;
import com.devflow.entity.PullRequestState;
import com.devflow.service.PullRequestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Pull request browsing (blueprint section 16).
 *
 * <p>Listing takes {@code repositoryId} as a query parameter rather than nesting
 * under {@code /api/repositories/{id}/pull-requests}, because the dashboard's
 * "recent activity" needs exactly the same query with no repository at all.
 */
@RestController
@RequestMapping("/api/pull-requests")
@RequiredArgsConstructor
@Tag(name = "Pull requests", description = "Browse synced pull requests and their changed files")
public class PullRequestController {

    /** Cap on {@code size}: a caller asking for 10 000 rows is a mistake, not a need. */
    private static final int MAX_PAGE_SIZE = 100;

    private final PullRequestService pullRequestService;

    @GetMapping
    @Operation(summary = "List pull requests, optionally filtered by repository and state")
    public ResponseEntity<PageResponse<PullRequestResponse>> list(
            @RequestParam(required = false) UUID repositoryId,
            @RequestParam(required = false) PullRequestState state,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        return ResponseEntity.ok(pullRequestService.list(repositoryId, state, pageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one pull request")
    public ResponseEntity<PullRequestResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(pullRequestService.get(id));
    }

    @GetMapping("/lookup")
    @Operation(summary = "Find a pull request by repository and number, the way GitHub links to it")
    public ResponseEntity<PullRequestResponse> lookup(
            @RequestParam UUID repositoryId,
            @Parameter(description = "The #42 shown on GitHub") @RequestParam int number
    ) {
        return ResponseEntity.ok(pullRequestService.getByNumber(repositoryId, number));
    }

    @GetMapping("/{id}/files")
    @Operation(summary = "List the changed files of a pull request (without their content)")
    public ResponseEntity<List<PullRequestFileResponse>> files(@PathVariable UUID id) {
        return ResponseEntity.ok(pullRequestService.listFiles(id));
    }

    @GetMapping("/{id}/files/{fileId}")
    @Operation(summary = "Get one changed file including its full content")
    public ResponseEntity<PullRequestFileResponse> file(@PathVariable UUID id, @PathVariable UUID fileId) {
        return ResponseEntity.ok(pullRequestService.getFile(id, fileId));
    }

    @PostMapping("/{id}/sync")
    @Operation(summary = "Re-import this pull request from GitHub, e.g. after a force-push")
    @PreAuthorize("hasAnyRole('ADMIN', 'DEVELOPER')")
    @Audited(action = "PULL_REQUEST_SYNCED", entityType = "PullRequest",
            description = "Re-imported a pull request from GitHub")
    public ResponseEntity<PullRequestResponse> resync(@PathVariable UUID id) {
        return ResponseEntity.ok(pullRequestService.resync(id));
    }

    /**
     * The "Analyze" button.
     *
     * <p>202, not 200: the response means the job was accepted, not that the review
     * exists. The UI re-reads {@code GET /api/pull-requests/{id}} to pick up the new
     * scores. VIEWER is excluded because an analysis costs GitHub API calls and CPU
     * - read-only access should not be a way to spend either.
     */
    @PostMapping("/{id}/analyze")
    @Operation(
            summary = "Queue an analysis of this pull request",
            description = "Returns 202 immediately. The analysis runs on a worker thread; poll the pull request for the updated scores."
    )
    @PreAuthorize("hasAnyRole('ADMIN', 'DEVELOPER')")
    @Audited(action = "ANALYSIS_REQUESTED", entityType = "PullRequest",
            description = "Queued an on-demand analysis of a pull request")
    public ResponseEntity<AnalysisQueuedResponse> analyze(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(pullRequestService.requestAnalysis(id));
    }
}
