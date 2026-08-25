package com.devflow.service;

import com.devflow.dto.AnalysisQueuedResponse;
import com.devflow.dto.PageResponse;
import com.devflow.dto.PullRequestFileResponse;
import com.devflow.dto.PullRequestResponse;
import com.devflow.entity.PullRequest;
import com.devflow.entity.PullRequestFile;
import com.devflow.entity.PullRequestState;
import com.devflow.entity.Repository;
import com.devflow.exception.ApiException;
import com.devflow.jobs.AnalysisJob;
import com.devflow.jobs.AnalysisJobProcessor;
import com.devflow.jobs.AnalysisJobQueue;
import com.devflow.repository.PullRequestFileRepository;
import com.devflow.repository.PullRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Reading pull requests and their files (blueprint section 16).
 *
 * <p>Access is derived entirely from repository access - there is no separate
 * per-PR permission - so every method here funnels through
 * {@link RepositoryService}. Duplicating the rule locally is how the two drift
 * apart and one of them ends up leaking.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PullRequestService {

    private final PullRequestRepository pullRequestRepository;
    private final PullRequestFileRepository fileRepository;
    private final RepositoryService repositoryService;
    private final PullRequestSyncService syncService;
    private final CurrentUserService currentUserService;
    private final AnalysisJobQueue jobQueue;
    private final AnalysisJobProcessor jobProcessor;

    /**
     * Pull requests across every repository the caller can see, or within one
     * repository when {@code repositoryId} is given.
     *
     * @param state optional filter; null means every state
     */
    @Transactional(readOnly = true)
    public PageResponse<PullRequestResponse> list(UUID repositoryId, PullRequestState state, Pageable pageable) {
        List<UUID> scope;
        if (repositoryId != null) {
            // Throws 404 when the caller has no access, so a guessed id cannot be
            // used to enumerate other people's pull requests.
            scope = List.of(repositoryService.requireReadAccess(repositoryId).getId());
        } else {
            // Loading the entities, not just the ids, keeps the mapping below free
            // of a query per row - see RepositoryService.visibleRepositories.
            scope = repositoryService.visibleRepositories().stream().map(Repository::getId).toList();
        }

        if (scope.isEmpty()) {
            return PageResponse.single(List.of());
        }

        Page<PullRequest> page = state == null
                ? pullRequestRepository.findByRepositoryIdInOrderByUpdatedAtDesc(scope, pageable)
                : pullRequestRepository.findByRepositoryIdInAndStateOrderByUpdatedAtDesc(scope, state, pageable);

        return PageResponse.of(page, PullRequestResponse::summaryFromEntity);
    }

    @Transactional(readOnly = true)
    public PullRequestResponse get(UUID pullRequestId) {
        return PullRequestResponse.fromEntity(requireAccess(pullRequestId));
    }

    /** Looks a PR up the way a human refers to it: {@code owner/repo#42}. */
    @Transactional(readOnly = true)
    public PullRequestResponse getByNumber(UUID repositoryId, int number) {
        Repository repository = repositoryService.requireReadAccess(repositoryId);
        PullRequest pullRequest = pullRequestRepository
                .findByRepositoryIdAndNumber(repository.getId(), number)
                .orElseThrow(() -> ApiException.notFound("Pull request #" + number + " not found"));
        return PullRequestResponse.fromEntity(pullRequest);
    }

    /** File list for the PR detail screen. Content is omitted - see the DTO. */
    @Transactional(readOnly = true)
    public List<PullRequestFileResponse> listFiles(UUID pullRequestId) {
        requireAccess(pullRequestId);
        return fileRepository.findByPullRequestId(pullRequestId).stream()
                .map(PullRequestFileResponse::fromEntity)
                .toList();
    }

    /** One file including its full content, for the side-by-side code view. */
    @Transactional(readOnly = true)
    public PullRequestFileResponse getFile(UUID pullRequestId, UUID fileId) {
        requireAccess(pullRequestId);
        PullRequestFile file = fileRepository.findById(fileId)
                .orElseThrow(() -> ApiException.notFound("File not found"));

        // Without this check, any file id would be readable through any PR the
        // caller happens to have access to.
        if (!file.getPullRequest().getId().equals(pullRequestId)) {
            throw ApiException.notFound("File not found");
        }
        return PullRequestFileResponse.withContent(file);
    }

    /** Re-imports the PR from GitHub, e.g. after a force-push. */
    @Transactional
    public PullRequestResponse resync(UUID pullRequestId) {
        PullRequest pullRequest = requireAccess(pullRequestId);
        Repository repository = repositoryService.requireWriteAccess(pullRequest.getRepository().getId());

        PullRequest refreshed = syncService.syncPullRequest(
                repository, pullRequest.getNumber(), currentUserService.githubTokenOrNull());

        return PullRequestResponse.fromEntity(refreshed);
    }

    /**
     * Queues an analysis of this pull request on the caller's behalf.
     *
     * <p>Goes through the same queue as a webhook delivery rather than analysing
     * inline. The alternative - running the rule engine inside the request - holds
     * an HTTP thread and a database connection for the whole analysis, and turns a
     * large pull request into a gateway timeout with no record that anything was
     * attempted.
     *
     * <p>{@code webhookEventId} is null on this path, so the worker has no delivery
     * row to update. That is why {@code AnalysisJobProcessor.markStatus} tolerates a
     * null id: the audit trail for a manual run is the log line and the review row
     * it produces, not a fabricated webhook event.
     *
     * <p>The switched-off case is rejected here instead of being queued and quietly
     * ignored by the worker. The user pressed a button; they should be told the
     * repository has analysis disabled, not watch a spinner end in nothing.
     */
    @Transactional(readOnly = true)
    public AnalysisQueuedResponse requestAnalysis(UUID pullRequestId) {
        PullRequest pullRequest = requireAccess(pullRequestId);
        Repository repository = repositoryService.requireWriteAccess(pullRequest.getRepository().getId());

        if (!repository.isAnalysisEnabled()) {
            throw ApiException.badRequest("Analysis is switched off for " + repository.getFullName());
        }

        jobQueue.enqueue(AnalysisJob.manual(repository.getFullName(), pullRequest.getNumber()));
        log.info("Manual analysis queued for {}#{} by {}",
                repository.getFullName(), pullRequest.getNumber(), currentUserService.require().getEmail());

        return AnalysisQueuedResponse.builder()
                .pullRequestId(pullRequest.getId())
                .repositoryFullName(repository.getFullName())
                .pullRequestNumber(pullRequest.getNumber())
                .pending(jobQueue.pending())
                .analysisEngineInstalled(jobProcessor.hasAnalysisPipeline())
                .queuedAt(Instant.now())
                .build();
    }

    /**
     * Loads a pull request the caller may read.
     *
     * <p>Package-private so the analysis and AI-review services can reuse it once
     * they exist, rather than each re-deriving the ownership chain.
     */
    PullRequest requireAccess(UUID pullRequestId) {
        PullRequest pullRequest = pullRequestRepository.findById(pullRequestId)
                .orElseThrow(() -> ApiException.notFound("Pull request not found"));
        repositoryService.requireReadAccess(pullRequest.getRepository().getId());
        return pullRequest;
    }
}
