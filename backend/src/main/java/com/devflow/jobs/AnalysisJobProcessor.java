package com.devflow.jobs;

import com.devflow.analysis.AnalysisPipeline;
import com.devflow.config.JobProperties;
import com.devflow.entity.PullRequest;
import com.devflow.entity.Repository;
import com.devflow.entity.WebhookEventStatus;
import com.devflow.repository.RepositoryRepository;
import com.devflow.repository.WebhookEventRepository;
import com.devflow.service.GitHubTokenResolver;
import com.devflow.service.PullRequestSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Does the work a queued {@link AnalysisJob} describes: pull the latest state of the
 * pull request from GitHub, then analyse it.
 *
 * <p>Shared by both queue implementations, so retry accounting and webhook-status
 * bookkeeping exist once rather than twice.
 *
 * <p><b>This method never throws.</b> A worker thread that propagates an exception
 * dies, and a dead worker is silent - the queue just stops draining. Every failure is
 * therefore turned into an {@link Outcome} the caller can act on.
 *
 * <p>Each step runs in its own transaction, deliberately. Analysis of a large diff
 * takes seconds; holding one transaction open across the GitHub calls and the rule
 * engine would pin a connection for the duration and turn a slow analysis into a pool
 * exhaustion incident.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnalysisJobProcessor {

    /** What happened, and specifically whether it is worth trying again. */
    public enum Outcome {
        PROCESSED,
        /** Valid, but there is nothing to do - unknown repository, analysis disabled. */
        IGNORED,
        /** Transient failure; the queue should re-enqueue if attempts remain. */
        RETRY,
        /** Permanent failure; retrying would fail identically. */
        FAILED
    }

    private final WebhookEventRepository webhookEventRepository;
    private final RepositoryRepository repositoryRepository;
    private final PullRequestSyncService syncService;
    private final GitHubTokenResolver tokenResolver;
    private final JobProperties jobProperties;

    /**
     * The analyser, if one is installed.
     *
     * <p>An {@code ObjectProvider} rather than a hard dependency: the queue is a
     * complete, testable subsystem on its own - sign a delivery, store it, queue it,
     * pick it up, sync from GitHub - and coupling its startup to the rule engine
     * would mean neither half could be brought up without the other.
     */
    private final ObjectProvider<AnalysisPipeline> analysisPipeline;

    public Outcome process(AnalysisJob job) {
        log.debug("Processing {}", job.describe());
        markStatus(job.webhookEventId(), WebhookEventStatus.PROCESSING, job.attempt(), null);

        try {
            Optional<Repository> found = repositoryRepository.findByFullName(job.repositoryFullName());
            if (found.isEmpty()) {
                return ignore(job, "repository is not connected to DevFlow");
            }

            Repository repository = found.get();
            if (!repository.isActive()) {
                return ignore(job, "repository has been disconnected");
            }
            if (!repository.isAnalysisEnabled()) {
                return ignore(job, "analysis is switched off for this repository");
            }

            String token = tokenResolver.forRepository(repository.getId());
            PullRequest pullRequest =
                    syncService.syncPullRequest(repository.getId(), job.pullRequestNumber(), token);

            analyse(pullRequest.getId(), job);

            markStatus(job.webhookEventId(), WebhookEventStatus.PROCESSED, job.attempt(), null);
            log.info("Completed {}", job.describe());
            return Outcome.PROCESSED;

        } catch (Exception e) {
            return fail(job, e);
        }
    }

    private void analyse(UUID pullRequestId, AnalysisJob job) {
        AnalysisPipeline pipeline = analysisPipeline.getIfAvailable();
        if (pipeline == null) {
            log.warn("No analysis pipeline installed; {} was synced but not reviewed", job.describe());
            return;
        }
        pipeline.analyze(pullRequestId, job.trigger());
    }

    private Outcome ignore(AnalysisJob job, String reason) {
        log.info("Ignoring {}: {}", job.describe(), reason);
        markStatus(job.webhookEventId(), WebhookEventStatus.IGNORED, job.attempt(), reason);
        return Outcome.IGNORED;
    }

    /**
     * Decides whether a failure is worth retrying.
     *
     * <p>The distinction that matters is "GitHub or the network was unhappy" versus
     * "this job can never succeed". Attempts are capped either way, so the worst case
     * of guessing wrong is a few wasted retries rather than a stuck queue.
     */
    private Outcome fail(AnalysisJob job, Exception e) {
        boolean retryable = job.attempt() < jobProperties.getMaxAttempts();
        String message = e.getClass().getSimpleName() + ": " + e.getMessage();

        if (retryable) {
            log.warn("Failed {} - will retry: {}", job.describe(), message);
            markStatus(job.webhookEventId(), WebhookEventStatus.RECEIVED, job.attempt(), message);
            return Outcome.RETRY;
        }

        // Logged with the stack trace only once attempts are exhausted, so the log
        // is not flooded with three copies of the same trace.
        log.error("Failed {} - giving up after {} attempt(s)", job.describe(), job.attempt(), e);
        markStatus(job.webhookEventId(), WebhookEventStatus.FAILED, job.attempt(), message);
        return Outcome.FAILED;
    }

    /**
     * Records progress against the stored delivery.
     *
     * <p>Silent no-op when the job has no delivery behind it - manual and demo runs
     * are legitimate and simply have nothing to update. Failures to write the status
     * are swallowed: losing the bookkeeping is bad, but letting it abort a job that
     * has already done its real work is worse.
     */
    private void markStatus(UUID webhookEventId, WebhookEventStatus status, int attempts, String error) {
        if (webhookEventId == null) {
            return;
        }
        try {
            webhookEventRepository.findById(webhookEventId).ifPresent(event -> {
                event.setStatus(status);
                event.setAttempts(attempts);
                event.setErrorMessage(truncate(error));
                if (status == WebhookEventStatus.PROCESSED
                        || status == WebhookEventStatus.FAILED
                        || status == WebhookEventStatus.IGNORED) {
                    event.setProcessedAt(Instant.now());
                }
                webhookEventRepository.save(event);
            });
        } catch (RuntimeException e) {
            log.warn("Could not update webhook event {}: {}", webhookEventId, e.getMessage());
        }
    }

    /** Keeps a runaway exception message out of the database. */
    private static String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= 2000 ? message : message.substring(0, 2000);
    }

    /** Exposed so the queues can size their own retry delays consistently. */
    public JobProperties settings() {
        return jobProperties;
    }

    /** True when a rule engine is wired in. Reported by the queue stats endpoint. */
    public boolean hasAnalysisPipeline() {
        return analysisPipeline.getIfAvailable() != null;
    }
}
