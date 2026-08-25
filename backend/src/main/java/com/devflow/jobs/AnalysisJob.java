package com.devflow.jobs;

import com.devflow.entity.ReviewTrigger;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * One unit of analysis work: "review pull request #N of this repository".
 *
 * <p>A record of identifiers rather than of entities, because the same value has to
 * survive a round trip through Redis as JSON and be picked up by a different process
 * minutes later. Passing a detached {@code PullRequest} would either fail to
 * serialise or arrive with stale data.
 *
 * @param webhookEventId the delivery that caused this job, so the worker can mark it
 *                       processed. Null for manual and demo runs, which have no
 *                       delivery behind them.
 * @param attempt        1 for a first try. Incremented on re-enqueue, and compared
 *                       against {@code devflow.jobs.max-attempts}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)   // a rolling deploy may read a newer job
public record AnalysisJob(
        UUID webhookEventId,
        String repositoryFullName,
        int pullRequestNumber,
        ReviewTrigger trigger,
        int attempt
) {

    public static AnalysisJob forWebhook(UUID webhookEventId, String repositoryFullName, int pullRequestNumber) {
        return new AnalysisJob(webhookEventId, repositoryFullName, pullRequestNumber, ReviewTrigger.WEBHOOK, 1);
    }

    public static AnalysisJob manual(String repositoryFullName, int pullRequestNumber) {
        return new AnalysisJob(null, repositoryFullName, pullRequestNumber, ReviewTrigger.MANUAL, 1);
    }

    public AnalysisJob nextAttempt() {
        return new AnalysisJob(webhookEventId, repositoryFullName, pullRequestNumber, trigger, attempt + 1);
    }

    /** Short form for log lines, which are the main way this queue is observed. */
    public String describe() {
        return repositoryFullName + "#" + pullRequestNumber + " (attempt " + attempt + ", " + trigger + ")";
    }
}
