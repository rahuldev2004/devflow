package com.devflow.ai;

import com.devflow.entity.AiVerdict;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What an AI reviewer produced: one verdict for the pull request, and prose for as many
 * findings as it got to.
 *
 * <p>{@link #annotations} is keyed by {@code review_findings} id and is deliberately
 * allowed to be smaller than the finding list. Both implementations cap it - the
 * heuristic one so a review of three hundred issues is not three hundred paragraphs, the
 * LLM one because the cap is also the bill. The un-annotated findings keep their rule
 * message and suggestion, which is what they would have had anyway.
 *
 * <p>The token and latency fields stay null in heuristic mode. That is the honest
 * answer - there was no model call, so there is no cost to report - and it is why
 * {@code ai_reviews} has them nullable.
 *
 * @param provider {@code heuristic}, or the provider name for a real call. The UI shows
 *                 this, because a user is entitled to know whether a model wrote the text
 */
public record AiReviewResult(
        String provider,
        String model,
        String summary,
        AiVerdict verdict,
        int confidence,
        List<String> strengths,
        List<String> concerns,
        List<String> recommendations,
        Map<UUID, FindingAnnotation> annotations,
        Integer promptTokens,
        Integer completionTokens,
        Long latencyMs,
        String rawResponse
) {

    public AiReviewResult {
        if (provider == null || provider.isBlank()) {
            throw new IllegalArgumentException("An AI review must say where it came from");
        }
        verdict = verdict == null ? AiVerdict.COMMENT : verdict;
        confidence = Math.clamp(confidence, 1, 100);
        strengths = strengths == null ? List.of() : List.copyOf(strengths);
        concerns = concerns == null ? List.of() : List.copyOf(concerns);
        recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
        annotations = annotations == null ? Map.of() : Map.copyOf(annotations);
    }

    /** True when a model was actually called, which is what makes the costs meaningful. */
    public boolean isFromModel() {
        return model != null && !model.isBlank();
    }

    public int annotatedCount() {
        return annotations.size();
    }
}
