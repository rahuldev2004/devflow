package com.devflow.ai;

/**
 * The AI review step (blueprint section 9), behind an interface for the same reason
 * {@code GitHubClient} is: DevFlow has to be fully usable with no API key, and that is
 * a deployment choice rather than a code path callers should know about.
 *
 * <p>Two implementations, selected by {@code devflow.integrations.ai}:
 *
 * <ul>
 *   <li>{@link HeuristicAiReviewService} - {@code heuristic}, the default. Writes the
 *       review from {@link RuleInsightCatalog}, DevFlow's own knowledge about its own
 *       rules. No key, no network, no per-review cost.
 *   <li>{@link LlmAiReviewService} - {@code llm}. Calls a provider, and falls back to
 *       the heuristic reviewer when the call fails.
 * </ul>
 *
 * <p>The fallback is the reason this interface has no checked exception and the
 * implementations are documented as not throwing. An analysis run that produced
 * forty real findings must not be marked failed because a model was rate-limited: the
 * findings are the product, the AI text is the polish.
 */
public interface AiReviewService {

    /**
     * Reviews one analysis run.
     *
     * <p>Must not throw. An implementation that cannot produce a review returns a
     * degraded one rather than failing, because the caller has already committed the
     * findings by this point.
     */
    AiReviewResult review(AiReviewRequest request);

    /** For the review page and the diagnostics endpoint - {@code heuristic} or a provider. */
    String provider();
}
