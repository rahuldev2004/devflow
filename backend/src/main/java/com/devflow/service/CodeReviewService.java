package com.devflow.service;

import com.devflow.dto.AiReviewResponse;
import com.devflow.dto.CodeReviewResponse;
import com.devflow.dto.PageResponse;
import com.devflow.dto.ReviewFindingResponse;
import com.devflow.dto.SecurityFindingResponse;
import com.devflow.entity.AnalysisStatus;
import com.devflow.entity.CodeReview;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.FindingStatus;
import com.devflow.entity.PullRequest;
import com.devflow.entity.Repository;
import com.devflow.entity.ReviewFinding;
import com.devflow.entity.Severity;
import com.devflow.exception.ApiException;
import com.devflow.repository.AiReviewRepository;
import com.devflow.repository.CodeReviewRepository;
import com.devflow.repository.ReviewFindingRepository;
import com.devflow.repository.SecurityFindingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Reading analysis results (blueprint sections 10 and 16).
 *
 * <p>Read-mostly by design. The analyser writes reviews through
 * {@link com.devflow.analysis.ReviewWriter} on a worker thread; the only write here is a
 * human's decision about a finding, which is the one part of a review a person owns.
 *
 * <p>Access is never checked against the review. It is derived from the pull request,
 * which derives it from the repository - one chain, defined once in
 * {@link PullRequestService#requireAccess}. A second implementation of the same rule is
 * how one of them eventually stops matching and starts leaking.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CodeReviewService {

    private final CodeReviewRepository codeReviewRepository;
    private final ReviewFindingRepository findingRepository;
    private final SecurityFindingRepository securityFindingRepository;
    private final AiReviewRepository aiReviewRepository;
    private final PullRequestService pullRequestService;
    private final RepositoryService repositoryService;

    /**
     * The review the pull request page shows: the newest one that finished.
     *
     * <p>Falls back to the newest attempt of any kind when none has completed, so that a
     * run which is still going or which failed is visible rather than looking like "never
     * analysed". The status field tells the UI which of those it is.
     */
    @Transactional(readOnly = true)
    public CodeReviewResponse latestForPullRequest(UUID pullRequestId) {
        pullRequestService.requireAccess(pullRequestId);

        CodeReview review = codeReviewRepository
                .findFirstByPullRequestIdAndStatusOrderByCompletedAtDesc(pullRequestId, AnalysisStatus.COMPLETED)
                .or(() -> codeReviewRepository.findFirstByPullRequestIdOrderByCreatedAtDesc(pullRequestId))
                .orElseThrow(() -> ApiException.notFound("This pull request has not been analysed yet"));

        return detail(review);
    }

    /**
     * Every run for one pull request, newest first, without their findings.
     *
     * <p>Unpaged: this is the history of one pull request, which is bounded by how many
     * times somebody pushed to a branch. A list rather than a page keeps the
     * quality-over-time sparkline on the PR page to a single request.
     */
    @Transactional(readOnly = true)
    public List<CodeReviewResponse> historyForPullRequest(UUID pullRequestId) {
        pullRequestService.requireAccess(pullRequestId);
        return codeReviewRepository.findByPullRequestIdOrderByCreatedAtDesc(pullRequestId).stream()
                .map(CodeReviewResponse::fromEntity)
                .toList();
    }

    /** One review with its findings - the code review detail screen. */
    @Transactional(readOnly = true)
    public CodeReviewResponse get(UUID reviewId) {
        return detail(requireAccess(reviewId));
    }

    /**
     * Reviews across a repository, newest first.
     *
     * <p>Paged, unlike the per-pull-request history: an active repository accumulates a
     * review per push across every branch, and that has no natural ceiling.
     */
    @Transactional(readOnly = true)
    public PageResponse<CodeReviewResponse> listForRepository(UUID repositoryId, Pageable pageable) {
        Repository repository = repositoryService.requireReadAccess(repositoryId);
        Page<CodeReview> page = codeReviewRepository.findByPullRequest_Repository_Id(repository.getId(), pageable);
        return PageResponse.of(page, CodeReviewResponse::fromEntity);
    }

    /**
     * Findings of one review, filtered and paged.
     *
     * <p>Both filters are optional and combine. Sorting comes from the {@code Pageable}
     * rather than being fixed here, because a page the caller can sort is the whole
     * reason this exists alongside the severity-ordered list in {@link #detail}.
     */
    @Transactional(readOnly = true)
    public PageResponse<ReviewFindingResponse> findings(UUID reviewId, FindingCategory category,
                                                       Severity severity, Pageable pageable) {
        CodeReview review = requireAccess(reviewId);
        UUID id = review.getId();

        Page<ReviewFinding> page;
        if (category != null && severity != null) {
            page = findingRepository.findByCodeReviewIdAndCategoryAndSeverity(id, category, severity, pageable);
        } else if (category != null) {
            page = findingRepository.findByCodeReviewIdAndCategory(id, category, pageable);
        } else if (severity != null) {
            page = findingRepository.findByCodeReviewIdAndSeverity(id, severity, pageable);
        } else {
            page = findingRepository.findByCodeReviewId(id, pageable);
        }
        return PageResponse.of(page, ReviewFindingResponse::fromEntity);
    }

    /** Security findings of one review, for the security tab of the review page. */
    @Transactional(readOnly = true)
    public List<SecurityFindingResponse> securityFindings(UUID reviewId) {
        CodeReview review = requireAccess(reviewId);
        return securityFindingRepository.findByCodeReviewId(review.getId()).stream()
                .map(SecurityFindingResponse::fromEntity)
                .toList();
    }

    /**
     * Records what a human decided about a finding.
     *
     * <p>Needs write access to the repository, not just read: marking a critical finding
     * resolved changes what everyone else sees, and a viewer should not be able to clear
     * the security dashboard.
     *
     * <p>The counters on the review and the pull request are deliberately left alone.
     * They describe what the analyser found on that commit, and a review whose
     * {@code criticalCount} drops because somebody clicked "ignore" is a review that can
     * no longer be compared with the one before it.
     */
    /**
     * One finding, with its pull request and repository named.
     *
     * <p>Read-only, and access-checked through the pull request that owns it rather than
     * against the finding itself: a finding carries no membership of its own, and the
     * only reason to be allowed to read one is being allowed to read the change it was
     * found in.
     *
     * <p>{@code fromEntityWithContext} walks two associations, which is safe here and
     * nowhere else - this method is transactional, so the lazy loads resolve.
     */
    @Transactional(readOnly = true)
    public ReviewFindingResponse finding(UUID findingId) {
        ReviewFinding finding = findingRepository.findById(findingId)
                .orElseThrow(() -> ApiException.notFound("Finding not found"));

        pullRequestService.requireAccess(finding.getCodeReview().getPullRequest().getId());
        return ReviewFindingResponse.fromEntityWithContext(finding);
    }

    @Transactional
    public ReviewFindingResponse updateFindingStatus(UUID findingId, FindingStatus status) {
        ReviewFinding finding = findingRepository.findById(findingId)
                .orElseThrow(() -> ApiException.notFound("Finding not found"));

        PullRequest pullRequest = finding.getCodeReview().getPullRequest();
        pullRequestService.requireAccess(pullRequest.getId());
        repositoryService.requireWriteAccess(pullRequest.getRepository().getId());

        FindingStatus previous = finding.getStatus();
        finding.setStatus(status);
        findingRepository.save(finding);

        log.info("Finding {} ({}) moved from {} to {}", findingId, finding.getRuleId(), previous, status);
        return ReviewFindingResponse.fromEntity(finding);
    }

    /**
     * A review with its findings attached, worst first.
     *
     * <p>Two queries rather than a join fetch: the findings are ordered by an explicit
     * severity ranking - see {@code findByCodeReviewIdSeverityOrdered} - and combining
     * that with the review row would either lose the ordering or return the review
     * repeated once per finding.
     *
     * <p>{@code aiReview} is a third query, and optional in the strict sense: a review
     * analysed before the AI layer ran, or one whose AI step failed, simply has no row.
     * The response is complete and useful without it, which is why nothing here treats
     * its absence as a problem.
     */
    private CodeReviewResponse detail(CodeReview review) {
        CodeReviewResponse response = CodeReviewResponse.fromEntity(review);
        response.setFindings(findingRepository.findByCodeReviewIdSeverityOrdered(review.getId()).stream()
                .map(ReviewFindingResponse::fromEntity)
                .toList());
        response.setSecurityFindings(securityFindingRepository.findByCodeReviewId(review.getId()).stream()
                .map(SecurityFindingResponse::fromEntity)
                .toList());
        aiReviewRepository.findByCodeReviewId(review.getId())
                .map(AiReviewResponse::fromEntity)
                .ifPresent(response::setAiReview);
        return response;
    }

    /**
     * Loads a review the caller may read.
     *
     * <p>404 rather than 403 when access is refused, which is what
     * {@link PullRequestService#requireAccess} does: telling a stranger that a review id
     * exists but is not theirs is itself information.
     */
    private CodeReview requireAccess(UUID reviewId) {
        CodeReview review = codeReviewRepository.findById(reviewId)
                .orElseThrow(() -> ApiException.notFound("Code review not found"));
        pullRequestService.requireAccess(review.getPullRequest().getId());
        return review;
    }
}
