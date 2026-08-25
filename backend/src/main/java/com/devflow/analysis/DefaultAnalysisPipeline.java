package com.devflow.analysis;

import com.devflow.ai.AiReviewRequest;
import com.devflow.ai.AiReviewService;
import com.devflow.ai.AiReviewWriter;
import com.devflow.entity.ReviewTrigger;
import com.devflow.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * The default {@link AnalysisPipeline}: open a run, analyse, record the result, explain it.
 *
 * <p>Four collaborators, in that order - {@link ReviewWriter} for the database,
 * {@link RuleEngine} for the rules, {@link ScoreCalculator} for the numbers, and an
 * {@link AiReviewService} for the prose. This class is only the sequence, and deliberately
 * holds no logic of its own beyond deciding which of the three terminal states a run
 * reached. Everything interesting is testable without it.
 *
 * <p>The middle step is the reason the shape is like this: the rule engine runs with no
 * transaction open and no managed entity in reach, so a rule cannot trigger a lazy load
 * or a write however hard it tries.
 *
 * <p>Once this bean exists, {@code AnalysisJobProcessor} stops logging "no analysis
 * pipeline installed" and starts producing reviews.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DefaultAnalysisPipeline implements AnalysisPipeline {

    private final ReviewWriter writer;
    private final RuleEngine engine;
    private final ScoreCalculator calculator;
    private final AiReviewWriter aiWriter;

    /**
     * The reviewer, if one is installed.
     *
     * <p>An {@code ObjectProvider} for the same reason {@code AnalysisJobProcessor} uses
     * one for this class: {@code devflow.integrations.ai} selects between two conditional
     * beans, and a third value - or none at all - should turn the AI step off rather than
     * refuse to start the application. The findings are the product; the summary is the
     * polish.
     */
    private final ObjectProvider<AiReviewService> aiReviewService;

    @Override
    public UUID analyze(UUID pullRequestId, ReviewTrigger trigger) {
        return analyze(pullRequestId, trigger, null);
    }

    /**
     * Analyses a pull request on behalf of a person.
     *
     * <p>The actor is recorded on the review so the UI can say who pressed Analyze.
     * Null for webhook and scheduled runs, which have no human behind them.
     *
     * @return the id of the {@code code_reviews} row, whatever state it ended in
     */
    public UUID analyze(UUID pullRequestId, ReviewTrigger trigger, User actor) {
        ReviewWriter.Run run = writer.begin(pullRequestId, trigger, actor);

        try {
            if (!run.hasFiles()) {
                // Normally means the pull request has not been synced from GitHub yet.
                writer.skip(run, "No files on record for this pull request yet.");
                return run.reviewId();
            }

            RuleEngine.AnalysisResult result = engine.analyze(run.files());
            if (result.filesAnalysed() == 0) {
                writer.skip(run, "Nothing analysable changed - %d file(s), all binary, generated or too large."
                        .formatted(run.files().size()));
                return run.reviewId();
            }

            ScoreCalculator.ScoreCard scores = calculator.score(result.findings());
            ReviewWriter.Completed completed = writer.complete(run, result, scores, summarise(result, scores));
            writer.applyRiskScore(pullRequestId, calculator.riskScore(scores, run.changedLines()));

            // Last, and after the risk score rather than before it. In llm mode this step
            // makes a network call with a thirty-second ceiling, and everything the UI
            // needs to render the review is already committed by the time it starts.
            explain(run, result, scores, completed);
            return run.reviewId();

        } catch (Exception e) {
            // Recorded, then rethrown. Recording is what stops the review row sitting at
            // IN_PROGRESS for ever; rethrowing is what lets AnalysisJobProcessor decide
            // whether the failure is worth a retry. Swallowing it here would report the
            // job as processed while the review says it failed.
            log.error("Analysis of pull request {} failed", pullRequestId, e);
            writer.fail(run.reviewId(), e.getClass().getSimpleName() + ": " + e.getMessage());
            throw e instanceof RuntimeException runtime
                    ? runtime
                    : new IllegalStateException("Analysis of " + pullRequestId + " failed", e);
        }
    }

    /**
     * The AI pass: a verdict on the pull request, and an explanation per finding.
     *
     * <p>Wrapped in a catch-all, and outside the one that fails the run. Everything a
     * developer can act on is committed before this is called, so a rate-limited model, a
     * DNS failure or a bug in the summariser must not turn a completed review into a
     * failed one - the review page would then show nothing at all instead of forty real
     * findings without their explanations.
     *
     * <p>{@link com.devflow.ai.LlmAiReviewService} already falls back to the heuristic
     * reviewer internally, so reaching this handler means something worse than a failed
     * provider call. Logged at warn rather than error for the same reason it is caught:
     * the run succeeded.
     */
    private void explain(ReviewWriter.Run run, RuleEngine.AnalysisResult result,
                         ScoreCalculator.ScoreCard scores, ReviewWriter.Completed completed) {
        AiReviewService reviewer = aiReviewService.getIfAvailable();
        if (reviewer == null) {
            log.debug("No AI reviewer installed - review {} keeps its rule-generated summary only",
                    run.reviewId());
            return;
        }

        try {
            AiReviewRequest request = new AiReviewRequest(
                    run.reviewId(),
                    completed.pullRequest(),
                    completed.findings(),
                    scores,
                    result.filesAnalysed(),
                    result.linesAnalysed(),
                    result.suppressedCount());
            aiWriter.attach(run.reviewId(), reviewer.review(request));
        } catch (Exception e) {
            log.warn("AI review of {} failed; the analysis itself stands: {}: {}",
                    run.reviewId(), e.getClass().getSimpleName(), e.getMessage(), e);
        }
    }

    /**
     * The line at the top of the review page.
     *
     * <p>Written to be read by someone who has thirty seconds: how much was looked at,
     * what was found, how bad the worst dimension is. The suppression sentence only
     * appears when it applies, because a cap that fires silently makes a truncated list
     * look like a complete one.
     */
    private String summarise(RuleEngine.AnalysisResult result, ScoreCalculator.ScoreCard scores) {
        StringBuilder summary = new StringBuilder();

        if (scores.total() == 0) {
            summary.append("No issues found in %d file(s), %d line(s) analysed."
                    .formatted(result.filesAnalysed(), result.linesAnalysed()));
            return summary.toString();
        }

        summary.append("%d issue(s) in %d file(s), %d line(s) analysed"
                .formatted(scores.total(), result.filesAnalysed(), result.linesAnalysed()));

        String breakdown = breakdown(scores);
        if (!breakdown.isEmpty()) {
            summary.append(": ").append(breakdown);
        }
        summary.append(". Overall score ").append(scores.overall()).append("/100");

        String weakest = weakest(scores);
        if (weakest != null) {
            summary.append(", weakest on ").append(weakest);
        }
        summary.append('.');

        if (result.suppressedCount() > 0) {
            summary.append(" A further %d finding(s) were suppressed by the reporting limits."
                    .formatted(result.suppressedCount()));
        }
        return summary.toString();
    }

    /** Non-zero severity counts, most severe first. */
    private String breakdown(ScoreCalculator.ScoreCard scores) {
        StringBuilder parts = new StringBuilder();
        append(parts, scores.critical(), "critical");
        append(parts, scores.high(), "high");
        append(parts, scores.medium(), "medium");
        append(parts, scores.low(), "low");
        append(parts, scores.info(), "info");
        return parts.toString();
    }

    private void append(StringBuilder parts, int count, String label) {
        if (count == 0) {
            return;
        }
        if (!parts.isEmpty()) {
            parts.append(", ");
        }
        parts.append(count).append(' ').append(label);
    }

    /**
     * The dimension that most needs attention, or null when none stands out.
     *
     * <p>Only reported below 70, because naming a "weakest" dimension on a review
     * scoring 95 across the board points at nothing and reads as a criticism.
     */
    private String weakest(ScoreCalculator.ScoreCard scores) {
        int lowest = Math.min(Math.min(scores.quality(), scores.security()),
                Math.min(scores.performance(), scores.maintainability()));
        if (lowest >= 70) {
            return null;
        }
        String name = lowest == scores.security() ? "security"
                : lowest == scores.quality() ? "quality"
                : lowest == scores.performance() ? "performance"
                : "maintainability";
        return name + " (" + lowest + "/100)";
    }
}
