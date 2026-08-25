package com.devflow.ai;

import com.devflow.entity.AiReview;
import com.devflow.entity.CodeReview;
import com.devflow.entity.ReviewFinding;
import com.devflow.repository.AiReviewRepository;
import com.devflow.repository.CodeReviewRepository;
import com.devflow.repository.ReviewFindingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Persists an {@link AiReviewResult}: one {@code ai_reviews} row, plus the three
 * {@code ai_*} columns on the findings it annotated.
 *
 * <p>Its own bean for the same mechanical reason {@code ReviewWriter} is one -
 * {@code @Transactional} is applied by a proxy, so the pipeline calling this on itself
 * would run it with no transaction at all, and with {@code open-in-view: false} that
 * surfaces as a lazy-loading failure on a worker thread rather than as anything that
 * points at the cause.
 *
 * <p>A fourth short transaction rather than an extension of the third. The AI step
 * happens between them and, in {@code llm} mode, involves a network call with a
 * thirty-second timeout - holding a pooled connection across that is how a burst of
 * webhooks turns into pool exhaustion.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiReviewWriter {

    /** Fits {@code ai_reviews.provider}. */
    private static final int PROVIDER_LIMIT = 50;

    /** Fits {@code ai_reviews.model}. */
    private static final int MODEL_LIMIT = 100;

    private final CodeReviewRepository codeReviewRepository;
    private final AiReviewRepository aiReviewRepository;
    private final ReviewFindingRepository reviewFindingRepository;

    /**
     * Writes the review and the annotations.
     *
     * <p>Throws on failure rather than swallowing, and that is deliberate: swallowing
     * inside a transaction commits whatever happened to succeed, which here would be an
     * {@code ai_reviews} row whose findings never got their explanations. Letting it out
     * rolls the whole AI step back cleanly, and the pipeline treats the loss of a summary
     * as non-fatal - the findings are the product.
     */
    @Transactional
    public void attach(UUID reviewId, AiReviewResult result) {
        CodeReview review = codeReviewRepository.findById(reviewId).orElse(null);
        if (review == null) {
            log.warn("Cannot attach an AI review to {} - the row is gone", reviewId);
            return;
        }

        // Re-analysis replaces rather than accumulates: two AI verdicts for one review
        // would make findByCodeReviewId ambiguous, and the UI would show whichever the
        // database happened to return.
        aiReviewRepository.findByCodeReviewId(reviewId).ifPresent(aiReviewRepository::delete);

        aiReviewRepository.save(AiReview.builder()
                .codeReview(review)
                .pullRequest(review.getPullRequest())
                .provider(truncate(result.provider(), PROVIDER_LIMIT))
                .model(truncate(result.model(), MODEL_LIMIT))
                .summary(result.summary())
                .verdict(result.verdict())
                .confidence(result.confidence())
                .strengths(result.strengths())
                .concerns(result.concerns())
                .recommendations(result.recommendations())
                .promptTokens(result.promptTokens())
                .completionTokens(result.completionTokens())
                .latencyMs(result.latencyMs())
                .rawResponse(result.rawResponse())
                .build());

        int annotated = annotate(result);
        log.debug("Attached a {} review to {}: {} finding(s) annotated",
                result.provider(), reviewId, annotated);
    }

    /**
     * Fills the {@code ai_*} columns on the annotated findings.
     *
     * <p>Loaded by id in one query rather than one per finding - this is the N+1 the
     * analyser's own {@code DF-PERF-010} would flag, and a class that writes an
     * explanation of that rule should not contain an instance of it.
     */
    private int annotate(AiReviewResult result) {
        if (result.annotations().isEmpty()) {
            return 0;
        }

        List<ReviewFinding> updated = new ArrayList<>(result.annotations().size());
        for (ReviewFinding finding : reviewFindingRepository.findAllById(result.annotations().keySet())) {
            FindingAnnotation annotation = result.annotations().get(finding.getId());
            if (annotation == null) {
                continue;
            }
            finding.setAiExplanation(annotation.explanation());
            finding.setAiSuggestedFix(annotation.suggestedFix());
            finding.setAiConfidence(annotation.confidence());
            updated.add(finding);
        }

        // A shortfall means an id in the result no longer has a row, which only happens if
        // something deleted findings mid-run. Worth a line, because it would otherwise show
        // up as findings that are mysteriously missing their explanation.
        if (updated.size() < result.annotations().size()) {
            log.warn("{} of {} annotated findings no longer exist",
                    result.annotations().size() - updated.size(), result.annotations().size());
        }
        reviewFindingRepository.saveAll(updated);
        return updated.size();
    }

    private static String truncate(String value, int limit) {
        if (value == null || value.length() <= limit) {
            return value;
        }
        return value.substring(0, limit);
    }
}
