package com.devflow.analysis;

import com.devflow.entity.AnalysisStatus;
import com.devflow.entity.CodeReview;
import com.devflow.entity.PullRequest;
import com.devflow.entity.PullRequestFile;
import com.devflow.entity.ReviewFinding;
import com.devflow.entity.ReviewTrigger;
import com.devflow.entity.SecurityFinding;
import com.devflow.entity.User;
import com.devflow.repository.CodeReviewRepository;
import com.devflow.repository.PullRequestFileRepository;
import com.devflow.repository.PullRequestRepository;
import com.devflow.repository.ReviewFindingRepository;
import com.devflow.repository.SecurityFindingRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The database half of an analysis run: three short transactions, with the slow part
 * happening between them.
 *
 * <p>A separate bean from {@link DefaultAnalysisPipeline} for a mechanical reason
 * rather than an aesthetic one. {@code @Transactional} is applied by a proxy, so a
 * method calling another method on {@code this} gets no transaction at all - and with
 * {@code spring.jpa.open-in-view: false} that surfaces as a lazy-loading failure on a
 * worker thread, which is a miserable thing to debug. Putting the transactional steps
 * on a collaborator makes the boundaries real.
 *
 * <p>Why they must be separate transactions at all: running forty-two rules over a
 * large diff takes seconds, and a transaction spanning that would hold a pooled
 * connection for the duration. Under a burst of webhooks that turns a slow analysis
 * into pool exhaustion, which takes the whole application down rather than one review.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReviewWriter {

    /** Fits {@code review_findings.title} and {@code security_findings.title}. */
    private static final int TITLE_LIMIT = 300;

    private static final int RULE_ID_LIMIT = 100;
    private static final int PATH_LIMIT = 1000;
    private static final int VULNERABILITY_TYPE_LIMIT = 150;
    private static final int CWE_LIMIT = 20;
    private static final int OWASP_LIMIT = 100;
    private static final int ERROR_LIMIT = 2000;

    private final PullRequestRepository pullRequestRepository;
    private final PullRequestFileRepository fileRepository;
    private final CodeReviewRepository codeReviewRepository;
    private final ReviewFindingRepository reviewFindingRepository;
    private final SecurityFindingRepository securityFindingRepository;

    /**
     * Everything the rule engine needs, read out while a transaction is still open.
     *
     * <p>{@link SourceFile} is a value type precisely so that this hand-off works:
     * the engine gets plain strings and cannot accidentally touch a lazy association
     * from a thread with no session attached.
     */
    public record Run(UUID reviewId, UUID pullRequestId, List<SourceFile> files, int changedLines) {

        public boolean hasFiles() {
            return !files.isEmpty();
        }
    }

    /**
     * What survives {@link #complete}: the findings with their row ids, and the pull
     * request as facts.
     *
     * <p>Returned rather than re-read because the AI step needs both and this transaction
     * already had them in hand. The alternative - the pipeline loading the pull request
     * again afterwards - is a second query for rows that were just written, and it would
     * happen with no transaction open, which is exactly where a lazy association turns
     * into a failure on a worker thread.
     */
    public record Completed(List<SavedFinding> findings, PullRequestFacts pullRequest) {

        public boolean hasFindings() {
            return !findings.isEmpty();
        }
    }

    /**
     * Opens a run: records it, marks the pull request as in progress, and reads the
     * files out as values.
     *
     * <p>Any earlier run for this pull request still sitting in a non-terminal state is
     * closed as failed first. That only happens when a worker died mid-analysis, and
     * leaving the row {@code IN_PROGRESS} for ever would make the UI show a spinner
     * that never resolves.
     */
    @Transactional
    public Run begin(UUID pullRequestId, ReviewTrigger trigger, User actor) {
        PullRequest pullRequest = pullRequestRepository.findById(pullRequestId)
                .orElseThrow(() -> new EntityNotFoundException("No pull request " + pullRequestId));

        abandonStaleRuns(pullRequestId);

        CodeReview review = codeReviewRepository.save(CodeReview.builder()
                .pullRequest(pullRequest)
                .status(AnalysisStatus.IN_PROGRESS)
                .triggerSource(trigger == null ? ReviewTrigger.WEBHOOK : trigger)
                .triggeredBy(actor)
                .startedAt(Instant.now())
                .build());

        pullRequest.setAnalysisStatus(AnalysisStatus.IN_PROGRESS);
        pullRequestRepository.save(pullRequest);

        List<SourceFile> files = fileRepository.findByPullRequestId(pullRequestId).stream()
                .map(SourceFile::from)
                .toList();

        return new Run(review.getId(), pullRequestId, files,
                pullRequest.getAdditions() + pullRequest.getDeletions());
    }

    /**
     * Closes a successful run: writes the findings, then the counters on both the
     * review and the pull request.
     *
     * <p>The pull request columns are a projection of this review rather than a running
     * total, which is what makes re-analysis idempotent - the second run overwrites the
     * first instead of adding to it. The review rows themselves are kept, because the
     * history is what the quality-over-time chart is drawn from.
     *
     * @return the saved findings paired with their row ids, and the pull request as facts,
     *         both of which the AI step needs and neither of which survives this method
     *         if it is not handed out
     */
    @Transactional
    public Completed complete(Run run, RuleEngine.AnalysisResult result, ScoreCalculator.ScoreCard scores,
                              String summary) {
        CodeReview review = require(run.reviewId());
        PullRequest pullRequest = review.getPullRequest();

        Written written = writeFindings(review, pullRequest, result);

        review.setStatus(AnalysisStatus.COMPLETED);
        review.setQualityScore(scores.quality());
        review.setSecurityScore(scores.security());
        review.setPerformanceScore(scores.performance());
        review.setMaintainabilityScore(scores.maintainability());
        review.setOverallScore(scores.overall());
        review.setFilesAnalyzed(result.filesAnalysed());
        review.setLinesAnalyzed(result.linesAnalysed());
        review.setFindingsCount(scores.total());
        review.setCriticalCount(scores.critical());
        review.setHighCount(scores.high());
        review.setMediumCount(scores.medium());
        review.setLowCount(scores.low());
        review.setInfoCount(scores.info());
        review.setSecurityFindingsCount(scores.securityFindings());
        review.setSummary(summary);
        finish(review);

        pullRequest.setAnalysisStatus(AnalysisStatus.COMPLETED);
        pullRequest.setQualityScore(scores.quality());
        pullRequest.setSecurityScore(scores.security());
        pullRequest.setOverallScore(scores.overall());
        pullRequest.setFindingsCount(scores.total());
        pullRequest.setCriticalFindingsCount(scores.critical());
        pullRequest.setHighFindingsCount(scores.high());
        pullRequest.setLastAnalyzedAt(review.getCompletedAt());
        pullRequestRepository.save(pullRequest);

        markAnalysed(written.byPath(), result.analysedPaths());
        log.info("Review {} completed: {} finding(s), overall {}/100, {}ms",
                review.getId(), scores.total(), scores.overall(), review.getDurationMs());

        return new Completed(written.saved(), PullRequestFacts.from(pullRequest));
    }

    /** Sets the risk score, which needs the diff size the pipeline already has. */
    @Transactional
    public void applyRiskScore(UUID pullRequestId, int riskScore) {
        pullRequestRepository.findById(pullRequestId).ifPresent(pullRequest -> {
            pullRequest.setRiskScore(riskScore);
            pullRequestRepository.save(pullRequest);
        });
    }

    /**
     * Closes a run that had nothing to look at.
     *
     * <p>{@code SKIPPED} rather than {@code COMPLETED} with a perfect score: a diff of
     * three PNGs is not clean code, and scoring it 100 would quietly inflate every
     * average built on top of these rows.
     */
    @Transactional
    public void skip(Run run, String reason) {
        CodeReview review = require(run.reviewId());
        review.setStatus(AnalysisStatus.SKIPPED);
        review.setSummary(reason);
        review.setFilesAnalyzed(0);
        finish(review);

        PullRequest pullRequest = review.getPullRequest();
        pullRequest.setAnalysisStatus(AnalysisStatus.SKIPPED);
        pullRequest.setLastAnalyzedAt(review.getCompletedAt());
        pullRequestRepository.save(pullRequest);
        log.info("Review {} skipped: {}", review.getId(), reason);
    }

    /**
     * Closes a run that broke.
     *
     * <p>Its own transaction, so it still commits after the analysis transaction rolled
     * back. A failure nobody can see is the one thing worse than the failure.
     */
    @Transactional
    public void fail(UUID reviewId, String message) {
        CodeReview review = codeReviewRepository.findById(reviewId).orElse(null);
        if (review == null) {
            log.error("Cannot mark review {} failed - the row is gone: {}", reviewId, message);
            return;
        }
        review.setStatus(AnalysisStatus.FAILED);
        review.setErrorMessage(truncate(message, ERROR_LIMIT));
        finish(review);

        PullRequest pullRequest = review.getPullRequest();
        pullRequest.setAnalysisStatus(AnalysisStatus.FAILED);
        pullRequestRepository.save(pullRequest);
    }

    /**
     * Writes every finding to {@code review_findings}, and the security ones to
     * {@code security_findings} as well.
     *
     * <p>The duplication is deliberate. {@code review_findings} is the complete list
     * for one review - the code review page pages through it, and its per-category
     * counts have to include security or the numbers on the page disagree with each
     * other. {@code security_findings} exists for a different query entirely: the
     * repository security dashboard, which spans every review and needs CWE, OWASP and
     * CVSS columns nothing else has. One table cannot serve both without either
     * nulls-everywhere or a join on every list render.
     *
     * @return the pull request's files keyed by path, since it was loaded here anyway,
     *         and every finding paired with the row it became
     */
    private Written writeFindings(CodeReview review, PullRequest pullRequest,
                                  RuleEngine.AnalysisResult result) {
        Map<String, PullRequestFile> byPath = new HashMap<>();
        for (PullRequestFile file : fileRepository.findByPullRequestId(pullRequest.getId())) {
            byPath.put(file.getFilePath(), file);
        }

        List<ReviewFinding> findings = new ArrayList<>(result.findings().size());
        List<SecurityFinding> security = new ArrayList<>();

        for (Finding finding : result.findings()) {
            PullRequestFile file = byPath.get(finding.filePath());
            findings.add(toReviewFinding(finding, review, file));
            if (finding.isSecurity()) {
                security.add(toSecurityFinding(finding, review, pullRequest, file));
            }
        }

        // saveAll returns the persisted entities in the order it was given them, which is
        // the order of result.findings() - that positional correspondence is what lets the
        // ids be zipped back onto the domain records below. Matching on
        // Finding.fingerprint() instead would work until two rules legitimately fire on the
        // same line, which they do by design.
        List<ReviewFinding> persisted = reviewFindingRepository.saveAll(findings);
        if (!security.isEmpty()) {
            securityFindingRepository.saveAll(security);
        }

        List<SavedFinding> saved = new ArrayList<>(persisted.size());
        for (int i = 0; i < persisted.size(); i++) {
            saved.add(new SavedFinding(persisted.get(i).getId(), result.findings().get(i)));
        }
        return new Written(byPath, List.copyOf(saved));
    }

    /**
     * What {@link #writeFindings} produces. Two unrelated things, returned together
     * because both were derived from work this method had to do regardless.
     */
    private record Written(Map<String, PullRequestFile> byPath, List<SavedFinding> saved) {
    }

    private ReviewFinding toReviewFinding(Finding finding, CodeReview review, PullRequestFile file) {
        return ReviewFinding.builder()
                .codeReview(review)
                .pullRequestFile(file)
                .ruleId(truncate(finding.ruleId(), RULE_ID_LIMIT))
                .category(finding.category())
                .severity(finding.severity())
                .title(truncate(finding.title(), TITLE_LIMIT))
                .message(finding.message())
                .suggestion(finding.suggestion())
                .codeSnippet(finding.codeSnippet())
                .filePath(truncate(finding.filePath(), PATH_LIMIT))
                .startLine(finding.startLine())
                .endLine(finding.endLine())
                .confidence(finding.confidence())
                .estimatedEffortMinutes(finding.estimatedEffortMinutes())
                .build();
    }

    private SecurityFinding toSecurityFinding(Finding finding, CodeReview review,
                                              PullRequest pullRequest, PullRequestFile file) {
        return SecurityFinding.builder()
                .codeReview(review)
                // Denormalised deliberately - see the entity. Taken from the pull
                // request rather than passed in, so it cannot disagree with the review.
                .repository(pullRequest.getRepository())
                .pullRequestFile(file)
                .ruleId(truncate(finding.ruleId(), RULE_ID_LIMIT))
                .severity(finding.severity())
                .vulnerabilityType(vulnerabilityType(finding))
                .title(truncate(finding.title(), TITLE_LIMIT))
                .description(finding.message())
                .remediation(finding.suggestion())
                .cweId(truncate(finding.cweId(), CWE_LIMIT))
                .owaspCategory(truncate(finding.owaspCategory(), OWASP_LIMIT))
                .cvssScore(finding.cvssScore())
                .filePath(truncate(finding.filePath(), PATH_LIMIT))
                .startLine(finding.startLine())
                .endLine(finding.endLine())
                .codeSnippet(finding.codeSnippet())
                .confidence(finding.confidence())
                .build();
    }

    /**
     * The column is {@code NOT NULL}, so a security rule that forgot to classify itself
     * would otherwise fail the whole run at flush time - losing forty other findings
     * over one missing string. Logged, because it is a bug in the rule.
     */
    private String vulnerabilityType(Finding finding) {
        String type = finding.vulnerabilityType();
        if (type == null || type.isBlank()) {
            log.warn("{} is a SECURITY finding with no vulnerabilityType", finding.ruleId());
            return "Unclassified";
        }
        return truncate(type, VULNERABILITY_TYPE_LIMIT);
    }

    /**
     * Marks the files the engine actually ran over.
     *
     * <p>Driven by the engine's own list rather than re-deciding here what counts as
     * analysable. Two copies of that judgement would eventually disagree, and the
     * disagreement would show up as a file the UI says was reviewed when it was not.
     */
    private void markAnalysed(Map<String, PullRequestFile> byPath, Set<String> analysed) {
        List<PullRequestFile> changed = new ArrayList<>();
        for (Map.Entry<String, PullRequestFile> entry : byPath.entrySet()) {
            boolean wasAnalysed = analysed.contains(entry.getKey());
            if (entry.getValue().isAnalyzed() != wasAnalysed) {
                entry.getValue().setAnalyzed(wasAnalysed);
                changed.add(entry.getValue());
            }
        }
        if (!changed.isEmpty()) {
            fileRepository.saveAll(changed);
        }
    }

    /**
     * A previous run left non-terminal by a dead worker.
     *
     * <p>Not a warning per run: this is the expected state after a restart mid-analysis,
     * and the new run is about to replace it anyway.
     */
    private void abandonStaleRuns(UUID pullRequestId) {
        for (CodeReview stale : codeReviewRepository.findByPullRequestIdOrderByCreatedAtDesc(pullRequestId)) {
            if (stale.getStatus().isTerminal()) {
                continue;
            }
            log.info("Abandoning stale review {} ({})", stale.getId(), stale.getStatus());
            stale.setStatus(AnalysisStatus.FAILED);
            stale.setErrorMessage("Superseded by a newer run; the previous one did not finish");
            finish(stale);
        }
    }

    private void finish(CodeReview review) {
        Instant completedAt = Instant.now();
        review.setCompletedAt(completedAt);
        review.setDurationMs(review.getStartedAt() == null
                ? null
                : Duration.between(review.getStartedAt(), completedAt).toMillis());
        codeReviewRepository.save(review);
    }

    private CodeReview require(UUID reviewId) {
        return codeReviewRepository.findById(reviewId)
                .orElseThrow(() -> new EntityNotFoundException("No code review " + reviewId));
    }

    /** Keeps a long generated title out of a {@code varchar(300)}. */
    private static String truncate(String value, int limit) {
        if (value == null || value.length() <= limit) {
            return value;
        }
        return value.substring(0, limit - 1) + "…";
    }
}
