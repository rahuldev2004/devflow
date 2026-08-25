package com.devflow.analysis;

import com.devflow.entity.ReviewTrigger;

import java.util.UUID;

/**
 * Runs the full review of one pull request: static analysis, scoring, and the AI
 * summary (blueprint sections 8 and 9).
 *
 * <p>An interface with exactly one method, so that the queue in
 * {@code com.devflow.jobs} depends on the <em>idea</em> of analysis rather than on
 * the analyser. That separation is what lets the webhook and queue machinery be
 * exercised on its own - a delivery can be signed, stored, queued and picked up with
 * no rule engine involved at all - and it keeps the retry and idempotency logic from
 * getting tangled up with rule evaluation.
 */
public interface AnalysisPipeline {

    /**
     * Analyses a pull request and records the result.
     *
     * <p>Expected to be idempotent per pull request: re-analysing supersedes the
     * previous run rather than adding to it, because GitHub re-delivers
     * {@code synchronize} on every push and each delivery reaches here.
     *
     * @return the id of the {@code code_reviews} row that was written
     */
    UUID analyze(UUID pullRequestId, ReviewTrigger trigger);
}
