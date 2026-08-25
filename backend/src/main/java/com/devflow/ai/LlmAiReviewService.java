package com.devflow.ai;

import com.devflow.analysis.Finding;
import com.devflow.analysis.PullRequestFacts;
import com.devflow.analysis.SavedFinding;
import com.devflow.analysis.ScoreCalculator.ScoreCard;
import com.devflow.config.AiProperties;
import com.devflow.entity.AiVerdict;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The real thing: a model writes the review. Active when
 * {@code devflow.integrations.ai=llm} and a key is present.
 *
 * <p>Layered over {@link HeuristicAiReviewService} rather than replacing it, which is the
 * important decision in this class. The heuristic review is computed first, unconditionally
 * and for free, and the model's output is merged over the top field by field. Three things
 * follow from that:
 *
 * <ul>
 *   <li>A failed, timed-out or rate-limited call costs nothing. The review that gets saved
 *       is the heuristic one, which is the same review the application would have produced
 *       with no key configured at all.
 *   <li>A model that annotates twelve of forty findings does not leave twenty-eight with
 *       empty explanation columns - they keep the catalog's text.
 *   <li>A malformed response degrades per field. If the JSON has a good summary and a
 *       nonsense verdict, the summary is kept and the verdict is not.
 * </ul>
 *
 * <p>The one thing it will not do is invent a line number. Findings are sent to the model
 * with an index, and the response is matched back by that index - so the model cannot
 * annotate a finding that does not exist, and cannot move one to a different file. The
 * locations on the review page are always the analyser's.
 *
 * <p>Supports the Anthropic Messages API and the OpenAI chat completions API, chosen by
 * {@code devflow.ai.provider}. Both are a single POST; the difference is the auth header,
 * the path and where the text sits in the response.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "devflow.integrations.ai", havingValue = "llm")
public class LlmAiReviewService implements AiReviewService {

    private static final String ANTHROPIC_VERSION_HEADER = "anthropic-version";
    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final String ANTHROPIC_KEY_HEADER = "x-api-key";

    private static final String ANTHROPIC_PATH = "/v1/messages";
    private static final String OPENAI_PATH = "/v1/chat/completions";

    /**
     * What the model is asked to be.
     *
     * <p>The instruction not to re-describe the finding is the one that earns its place.
     * Without it the explanation comes back as a paraphrase of the message the rule
     * already wrote, and the review is twice as long and no more useful - the same failure
     * the heuristic reviewer is designed around.
     */
    private static final String SYSTEM_PROMPT = """
            You are a senior engineer reviewing a pull request. A static analyser has \
            already run and found the issues listed below; your job is to explain and \
            prioritise them, not to find more.

            For each finding you are given the rule's own message and suggestion. Do not \
            restate them. Add what the rule could not: why this matters in consequence \
            terms, and what the corrected code looks like.

            Rules you must follow:
            - Refer to findings only by the index given. Never invent a file or line.
            - If a finding looks like a false positive, say so plainly and score its \
            confidence low. That is more useful than a confident explanation of a \
            non-problem.
            - Be specific and brief. No preamble, no restating the question, no praise \
            that is not backed by something in the data.
            - Reply with a single JSON object and nothing else - no prose before it, no \
            code fence around it.

            The JSON shape:
            {
              "summary": "two or three sentences a reviewer reads first",
              "verdict": "APPROVE" | "COMMENT" | "REQUEST_CHANGES",
              "confidence": 0-100,
              "strengths": ["..."],
              "concerns": ["..."],
              "recommendations": ["..."],
              "findings": [
                {"index": 1, "explanation": "why it matters", "suggestedFix": "the fix, with code", "confidence": 0-100}
              ]
            }
            """;

    private final HeuristicAiReviewService heuristic;
    private final AiProperties properties;
    private final ObjectMapper objectMapper;
    private final WebClient webClient;
    private final Duration timeout;
    private final boolean enabled;

    public LlmAiReviewService(RuleInsightCatalog catalog,
                              AiProperties properties,
                              ObjectMapper objectMapper,
                              WebClient.Builder webClientBuilder) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.timeout = Duration.ofSeconds(properties.getTimeoutSeconds());
        // Constructed rather than injected: the heuristic bean is conditional on the mode
        // being 'heuristic', so in this mode it does not exist. It needs nothing but the
        // catalog and the properties, and having it as a field rather than a bean also
        // makes the fallback path obvious from here.
        this.heuristic = new HeuristicAiReviewService(catalog, properties);
        this.enabled = properties.hasCredential();

        if (!enabled) {
            // Not a startup failure. Someone setting AI_MODE=llm without a key has made a
            // mistake worth shouting about, but taking the application down over it would
            // also take down the forty-two rules that need no key at all.
            log.warn("devflow.integrations.ai=llm but no devflow.ai.api-key is set - "
                    + "every review will be generated heuristically. Set AI_API_KEY to enable the model.");
            this.webClient = null;
            return;
        }

        String baseUrl = properties.resolvedBaseUrl();
        this.webClient = webClientBuilder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.USER_AGENT, "DevFlow")
                .build();
        log.info("AI reviewer active: {} {} at {}", properties.getProvider(), properties.getModel(), baseUrl);
    }

    @Override
    public String provider() {
        return enabled ? properties.getProvider() : HeuristicAiReviewService.PROVIDER;
    }

    /**
     * Reviews the run, with the heuristic result as the floor.
     *
     * <p>Never throws, as the interface requires. The findings are already committed by
     * the time this runs, and a rate-limited model must not turn a completed analysis into
     * a failed one.
     */
    @Override
    public AiReviewResult review(AiReviewRequest request) {
        AiReviewResult baseline = heuristic.review(request);
        if (!enabled) {
            return baseline;
        }

        List<SavedFinding> sent = capped(request);
        long startedAt = System.nanoTime();
        try {
            String raw = call(prompt(request, sent));
            long latencyMs = elapsedMs(startedAt);
            return merge(baseline, raw, sent, latencyMs);
        } catch (Exception e) {
            // Deliberately broad. Everything from a DNS failure to a Jackson parse error
            // has the same correct response - keep the heuristic review - and enumerating
            // the exception types would only risk missing one.
            log.warn("AI review of {} fell back to heuristic after {}ms: {}: {}",
                    request.reviewId(), elapsedMs(startedAt), e.getClass().getSimpleName(), e.getMessage());
            return degraded(baseline, e);
        }
    }

    // --- The call ------------------------------------------------------------

    private String call(String userPrompt) {
        boolean anthropic = properties.isAnthropic();
        String path = anthropic ? ANTHROPIC_PATH : OPENAI_PATH;

        WebClient.RequestBodySpec spec = webClient.post().uri(path);
        if (anthropic) {
            spec.header(ANTHROPIC_KEY_HEADER, properties.getApiKey())
                    .header(ANTHROPIC_VERSION_HEADER, ANTHROPIC_VERSION);
        } else {
            spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey());
        }

        String response = spec
                .bodyValue(anthropic ? anthropicBody(userPrompt) : openAiBody(userPrompt))
                .retrieve()
                .bodyToMono(String.class)
                .block(timeout);

        if (response == null || response.isBlank()) {
            throw new IllegalStateException("The provider returned an empty body");
        }
        return response;
    }

    private Map<String, Object> anthropicBody(String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.getModel());
        body.put("max_tokens", properties.getMaxTokens());
        body.put("temperature", properties.getTemperature());
        body.put("system", SYSTEM_PROMPT);
        body.put("messages", List.of(Map.of("role", "user", "content", userPrompt)));
        return body;
    }

    private Map<String, Object> openAiBody(String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.getModel());
        body.put("max_tokens", properties.getMaxTokens());
        body.put("temperature", properties.getTemperature());
        // Asked for as well as instructed. The instruction alone is usually enough; this
        // removes the code-fence case entirely on providers that honour it.
        body.put("response_format", Map.of("type", "json_object"));
        body.put("messages", List.of(
                Map.of("role", "system", "content", SYSTEM_PROMPT),
                Map.of("role", "user", "content", userPrompt)));
        return body;
    }

    // --- The prompt ----------------------------------------------------------

    /**
     * Everything the model sees, and therefore everything that leaves the building.
     *
     * <p>Worth being deliberate about: the code snippets go, because an explanation
     * without the code is guesswork. Nothing else about the repository does - no file
     * tree, no unchanged code, no author email, no organisation.
     */
    private String prompt(AiReviewRequest request, List<SavedFinding> sent) {
        PullRequestFacts pullRequest = request.pullRequest();
        ScoreCard scores = request.scores();
        StringBuilder prompt = new StringBuilder(4096);

        prompt.append("## Pull request\n\n");
        append(prompt, "Title", pullRequest.title());
        append(prompt, "Author", pullRequest.authorLogin());
        append(prompt, "Branch", pullRequest.headBranch() + " -> " + pullRequest.baseBranch());
        append(prompt, "Size", "+" + pullRequest.additions() + "/-" + pullRequest.deletions()
                + " over " + pullRequest.changedFilesCount() + " file(s), "
                + pullRequest.commitsCount() + " commit(s)");
        append(prompt, "Analysed", request.filesAnalysed() + " file(s), "
                + request.linesAnalysed() + " line(s)");
        if (pullRequest.hasDescription()) {
            prompt.append("\nDescription:\n").append(pullRequest.description().strip()).append('\n');
        }

        prompt.append("\n## Scores already computed by the analyser\n\n");
        prompt.append("Quality ").append(scores.quality())
                .append(", security ").append(scores.security())
                .append(", performance ").append(scores.performance())
                .append(", maintainability ").append(scores.maintainability())
                .append(", overall ").append(scores.overall()).append(" (all out of 100).\n");
        prompt.append(scores.total()).append(" finding(s): ")
                .append(scores.critical()).append(" critical, ")
                .append(scores.high()).append(" high, ")
                .append(scores.medium()).append(" medium, ")
                .append(scores.low()).append(" low, ")
                .append(scores.info()).append(" info.\n");
        prompt.append("Do not recompute these. Your verdict should be consistent with them.\n");
        if (request.suppressedCount() > 0) {
            prompt.append(request.suppressedCount())
                    .append(" further finding(s) were suppressed by the reporting limits.\n");
        }

        if (sent.isEmpty()) {
            prompt.append("\n## Findings\n\nNone. Say so, and keep it short.\n");
            return prompt.toString();
        }

        prompt.append("\n## Findings (annotate by index)\n");
        for (int i = 0; i < sent.size(); i++) {
            appendFinding(prompt, i + 1, sent.get(i).finding());
        }
        if (sent.size() < request.findings().size()) {
            prompt.append("\nThe worst ").append(sent.size()).append(" of ")
                    .append(request.findings().size())
                    .append(" findings are listed; the rest are lower severity.\n");
        }
        return prompt.toString();
    }

    private void appendFinding(StringBuilder prompt, int index, Finding finding) {
        prompt.append("\n### ").append(index).append(". [").append(finding.severity())
                .append('/').append(finding.category()).append("] ").append(finding.title())
                .append('\n');
        append(prompt, "Rule", finding.ruleId() + " (detection confidence "
                + finding.confidence() + "/100)");
        append(prompt, "Location", location(finding));
        append(prompt, "Rule says", finding.message());
        append(prompt, "Rule suggests", finding.suggestion());
        if (finding.codeSnippet() != null && !finding.codeSnippet().isBlank()) {
            prompt.append("Code:\n```\n").append(finding.codeSnippet().strip()).append("\n```\n");
        }
    }

    private static void append(StringBuilder prompt, String label, String value) {
        if (value != null && !value.isBlank()) {
            prompt.append(label).append(": ").append(value.strip()).append('\n');
        }
    }

    private static String location(Finding finding) {
        if (finding.filePath() == null) {
            return null;
        }
        return finding.startLine() == null
                ? finding.filePath()
                : finding.filePath() + ":" + finding.startLine();
    }

    /** Worst-first, cut to the configured cap - the same cap the heuristic reviewer uses. */
    private List<SavedFinding> capped(AiReviewRequest request) {
        List<SavedFinding> ordered = request.worstFirst();
        int cap = Math.max(1, properties.getMaxFindingsPerReview());
        return ordered.size() <= cap ? ordered : List.copyOf(ordered.subList(0, cap));
    }

    // --- The response --------------------------------------------------------

    /**
     * Overlays the model's answer onto the heuristic one, field by field.
     *
     * <p>Every field is independently optional. That is what makes a partially-wrong
     * response useful instead of fatal, and it is the reason nothing in here throws on a
     * missing key.
     */
    private AiReviewResult merge(AiReviewResult baseline, String rawResponse,
                                 List<SavedFinding> sent, long latencyMs) throws Exception {
        JsonNode envelope = objectMapper.readTree(rawResponse);
        JsonNode review = objectMapper.readTree(extractJson(text(envelope)));

        Map<UUID, FindingAnnotation> annotations = new LinkedHashMap<>(baseline.annotations());
        int overlaid = overlay(annotations, review.path("findings"), sent);

        log.info("AI review from {} in {}ms: {} of {} finding(s) annotated by the model",
                properties.getModel(), latencyMs, overlaid, sent.size());

        return new AiReviewResult(
                properties.getProvider(),
                properties.getModel(),
                textOr(review, "summary", baseline.summary()),
                verdictOr(review.path("verdict"), baseline.verdict()),
                review.path("confidence").isNumber()
                        ? review.path("confidence").asInt()
                        : baseline.confidence(),
                stringsOr(review.path("strengths"), baseline.strengths()),
                stringsOr(review.path("concerns"), baseline.concerns()),
                stringsOr(review.path("recommendations"), baseline.recommendations()),
                annotations,
                usage(envelope, "input_tokens", "prompt_tokens"),
                usage(envelope, "output_tokens", "completion_tokens"),
                latencyMs,
                rawResponse);
    }

    /**
     * Applies the model's per-finding text, matching on the index it was given.
     *
     * <p>An index outside the range is skipped rather than clamped. A model that returns
     * finding 99 of 25 has lost track of the list, and attaching its text to finding 25
     * would put a confident explanation on the wrong line - the one failure mode that
     * would make the whole review untrustworthy.
     */
    private int overlay(Map<UUID, FindingAnnotation> annotations, JsonNode findings,
                        List<SavedFinding> sent) {
        if (!findings.isArray()) {
            return 0;
        }
        int overlaid = 0;
        for (JsonNode node : findings) {
            int index = node.path("index").asInt(-1);
            if (index < 1 || index > sent.size()) {
                log.debug("Ignoring an annotation for out-of-range finding index {}", index);
                continue;
            }
            SavedFinding target = sent.get(index - 1);
            FindingAnnotation existing = annotations.get(target.id());
            String explanation = string(node, "explanation");
            String fix = string(node, "suggestedFix");
            if (explanation == null && fix == null) {
                continue;
            }
            annotations.put(target.id(), new FindingAnnotation(
                    explanation != null ? explanation : existing == null ? null : existing.explanation(),
                    fix != null ? fix : existing == null ? null : existing.suggestedFix(),
                    node.path("confidence").isNumber()
                            ? node.path("confidence").asInt()
                            : existing == null ? target.finding().confidence() : existing.confidence()));
            overlaid++;
        }
        return overlaid;
    }

    /** The assistant text, from whichever shape this provider uses. */
    private String text(JsonNode envelope) {
        JsonNode anthropic = envelope.path("content");
        if (anthropic.isArray()) {
            for (JsonNode block : anthropic) {
                if ("text".equals(block.path("type").asText()) && block.hasNonNull("text")) {
                    return block.path("text").asText();
                }
            }
        }
        JsonNode openAi = envelope.path("choices").path(0).path("message").path("content");
        if (openAi.isTextual()) {
            return openAi.asText();
        }
        throw new IllegalStateException("No assistant text in the provider response");
    }

    /**
     * The JSON object out of a reply that may have wrapped it.
     *
     * <p>The system prompt asks for bare JSON and a good model complies. This exists for
     * the ones that add a code fence or a sentence of preamble anyway - which is common
     * enough that failing on it would make live mode flaky for no reason.
     */
    private static String extractJson(String text) {
        String trimmed = text.strip();
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("No JSON object in the model reply");
        }
        return trimmed.substring(start, end + 1);
    }

    /** Token counts, under whichever name this provider uses. Null when absent. */
    private static Integer usage(JsonNode envelope, String anthropicName, String openAiName) {
        JsonNode usage = envelope.path("usage");
        for (String name : List.of(anthropicName, openAiName)) {
            if (usage.path(name).isNumber()) {
                return usage.path(name).asInt();
            }
        }
        return null;
    }

    private static String string(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            return null;
        }
        return value.asText().strip();
    }

    private static String textOr(JsonNode node, String field, String fallback) {
        String value = string(node, field);
        return value == null ? fallback : value;
    }

    private static List<String> stringsOr(JsonNode array, List<String> fallback) {
        if (!array.isArray() || array.isEmpty()) {
            return fallback;
        }
        List<String> values = new ArrayList<>(array.size());
        for (JsonNode item : array) {
            if (item.isTextual() && !item.asText().isBlank()) {
                values.add(item.asText().strip());
            }
        }
        return values.isEmpty() ? fallback : values;
    }

    private static AiVerdict verdictOr(JsonNode node, AiVerdict fallback) {
        if (!node.isTextual()) {
            return fallback;
        }
        try {
            return AiVerdict.valueOf(node.asText().strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("Model returned an unknown verdict '{}' - keeping {}", node.asText(), fallback);
            return fallback;
        }
    }

    /**
     * The heuristic review, with the failure recorded where a failure belongs.
     *
     * <p>{@code raw_response} exists for debugging a bad review, and "the call did not
     * happen, here is why" is the most useful thing it can hold. The provider stays
     * {@code heuristic} because that is genuinely where this text came from - claiming
     * otherwise would make {@code countByProvider} a lie.
     */
    private static AiReviewResult degraded(AiReviewResult baseline, Exception cause) {
        return new AiReviewResult(
                baseline.provider(),
                baseline.model(),
                baseline.summary(),
                baseline.verdict(),
                baseline.confidence(),
                baseline.strengths(),
                baseline.concerns(),
                baseline.recommendations(),
                baseline.annotations(),
                null, null, null,
                "The model call failed and this review was generated heuristically. "
                        + cause.getClass().getSimpleName() + ": " + cause.getMessage());
    }

    private static long elapsedMs(long startedAtNanos) {
        return (System.nanoTime() - startedAtNanos) / 1_000_000L;
    }
}
