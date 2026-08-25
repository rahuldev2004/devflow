package com.devflow.ai;

import com.devflow.analysis.Finding;
import com.devflow.analysis.PullRequestFacts;
import com.devflow.analysis.SavedFinding;
import com.devflow.analysis.ScoreCalculator.ScoreCard;
import com.devflow.config.AiProperties;
import com.devflow.entity.AiVerdict;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The default reviewer: writes the review from DevFlow's own knowledge of its own rules.
 *
 * <p>This is the implementation that makes the no-API-key path worth having rather than a
 * stub. A rule already reports what is wrong at a line and what to do about it; this
 * layer adds the two things a rule has no room for - why the issue matters, and the fix
 * as code - from {@link RuleInsightCatalog}. That text was written once, by hand, per
 * rule, which is why it is specific.
 *
 * <p>What it is not: it does not read the code. Every sentence here is derived from the
 * finding set, the scores and the pull request's shape, so it cannot tell you that this
 * particular loop is hot or that this abstraction is wrong. The bullets are conditional
 * on real data throughout - {@link #strengths} is built from what did <em>not</em> match,
 * which is the only honest way to say something positive without having understood the
 * code - so two different pull requests get genuinely different text. But the ceiling is
 * real, and {@link LlmAiReviewService} is what raises it.
 *
 * <p>The alternative would have been one template with the numbers substituted in. That
 * reads convincingly for the first two reviews and then becomes noise a user learns to
 * scroll past, which is worse than having no summary at all.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "devflow.integrations.ai", havingValue = "heuristic", matchIfMissing = true)
public class HeuristicAiReviewService implements AiReviewService {

    /** Stored in {@code ai_reviews.provider}, and shown in the UI. */
    public static final String PROVIDER = "heuristic";

    /** Below this the verdict is REQUEST_CHANGES on the score alone. */
    private static final int REQUEST_CHANGES_BELOW = 50;

    /** Below this it is at least worth a comment. */
    private static final int COMMENT_BELOW = 80;

    /** Under this detection confidence the explanation says so before saying anything else. */
    private static final int HEDGE_BELOW = 60;

    /** Past this many lines a clean result stops being strong evidence of anything. */
    private static final int BIG_DIFF_LINES = 1000;

    /** Past this many findings, working through them in file order stops being viable. */
    private static final int TOO_MANY_FINDINGS = 20;

    private static final int MAX_STRENGTHS = 4;
    private static final int MAX_CONCERNS = 6;
    private static final int MAX_RECOMMENDATIONS = 5;

    /**
     * The rules where the fix has an ordering constraint: rotate first, then delete.
     *
     * <p>Called out separately because it is the one piece of advice in the whole catalog
     * that is useless if followed in the wrong order - removing a key from the source
     * without rotating it leaves a working key in the git history, and the developer now
     * believes the problem is fixed.
     */
    private static final Set<String> CREDENTIAL_RULES =
            Set.of("DF-SEC-001", "DF-SEC-002", "DF-SEC-003", "DF-SEC-004", "DF-SEC-014");

    private final RuleInsightCatalog catalog;
    private final AiProperties properties;
    private final long securityRuleCount;

    public HeuristicAiReviewService(RuleInsightCatalog catalog, AiProperties properties) {
        this.catalog = catalog;
        this.properties = properties;
        // Counted rather than hardcoded, so the sentence "none of the N security checks
        // matched" cannot drift away from the truth when a rule is added.
        this.securityRuleCount = catalog.ruleIds().stream()
                .filter(id -> id.startsWith("DF-SEC-"))
                .count();
    }

    @Override
    public String provider() {
        return PROVIDER;
    }

    @Override
    public AiReviewResult review(AiReviewRequest request) {
        AiVerdict verdict = verdict(request.scores());
        Map<UUID, FindingAnnotation> annotations = annotate(request);

        log.debug("Heuristic review of {}: {}, {} of {} finding(s) annotated",
                request.reviewId(), verdict, annotations.size(), request.findings().size());

        return new AiReviewResult(
                PROVIDER,
                // No model, so no model name. The UI reads this to decide whether to say
                // "generated from DevFlow's rule knowledge" instead of naming one.
                null,
                summary(request, verdict, annotations.size()),
                verdict,
                verdictConfidence(request, verdict),
                strengths(request),
                concerns(request),
                recommendations(request, annotations.size()),
                annotations,
                // Costs are for real calls. Reporting zero would imply a free model call
                // happened; null says there was none.
                null, null, null, null);
    }

    // --- Per-finding ---------------------------------------------------------

    /**
     * Annotates the worst findings, up to the configured cap.
     *
     * <p>Worst-first matters more than it looks. The engine returns findings in file
     * order, so capping the raw list would annotate whatever happens to sit early in the
     * tree and leave a critical finding in the last file with no explanation.
     */
    private Map<UUID, FindingAnnotation> annotate(AiReviewRequest request) {
        int cap = Math.max(1, properties.getMaxFindingsPerReview());
        Map<UUID, FindingAnnotation> annotations = new LinkedHashMap<>();

        for (SavedFinding saved : request.worstFirst()) {
            if (annotations.size() >= cap) {
                break;
            }
            annotations.put(saved.id(), annotate(saved.finding()));
        }
        return annotations;
    }

    private FindingAnnotation annotate(Finding finding) {
        RuleInsight insight = catalog.forRule(finding.ruleId(), finding.category());
        return new FindingAnnotation(
                explanation(finding, insight),
                fix(insight),
                confidence(finding, insight));
    }

    /**
     * The impact, prefixed with a hedge when the rule is not sure it found what it
     * thinks it found.
     *
     * <p>The hedge is a feature. A regex that matched a variable called {@code password}
     * in a test fixture is reporting a real match and a false problem, and an explanation
     * that describes the consequences of a leaked credential in that case teaches the
     * reader to distrust the ones that are real.
     */
    private String explanation(Finding finding, RuleInsight insight) {
        if (finding.confidence() >= HEDGE_BELOW) {
            return insight.impact();
        }
        return """
                Worth confirming before acting on this one: the rule is %d%% confident, \
                and at that level the pattern has usually matched something that resembles \
                the problem rather than the problem itself.

                %s""".formatted(finding.confidence(), insight.impact());
    }

    private String fix(RuleInsight insight) {
        if (!insight.hasExample()) {
            return insight.approach();
        }
        return insight.approach() + "\n\n" + insight.example();
    }

    /**
     * Detection confidence times advice confidence.
     *
     * <p>Composed rather than copied from the rule, because "how much should I trust
     * this" is two questions at once: is the detection right, and is the advice right.
     * A near-certain detection paired with advice that depends on context - a magic
     * number that might genuinely be self-explanatory - should not read as certain.
     */
    private int confidence(Finding finding, RuleInsight insight) {
        return (int) Math.round(finding.confidence() / 100.0 * insight.adviceConfidence());
    }

    // --- Pull-request level --------------------------------------------------

    private AiVerdict verdict(ScoreCard scores) {
        if (scores.critical() > 0 || scores.overall() < REQUEST_CHANGES_BELOW) {
            return AiVerdict.REQUEST_CHANGES;
        }
        if (scores.high() > 0 || scores.overall() < COMMENT_BELOW) {
            return AiVerdict.COMMENT;
        }
        return AiVerdict.APPROVE;
    }

    /**
     * How sure the reviewer is about its own verdict.
     *
     * <p>Asymmetric on purpose, because the two directions rest on different evidence.
     * REQUEST_CHANGES is backed by findings, so its confidence is the rules' confidence
     * in them. APPROVE is backed by an absence, and an absence of findings is weak
     * evidence in proportion to how much code the rules had to be wrong about - which is
     * why a clean 4000-line diff scores lower here than a clean 40-line one.
     */
    private int verdictConfidence(AiReviewRequest request, AiVerdict verdict) {
        if (verdict == AiVerdict.REQUEST_CHANGES) {
            return Math.clamp(strongestDetection(request), 55, 95);
        }
        if (verdict == AiVerdict.COMMENT) {
            return 75;
        }
        int lines = request.pullRequest().changedLines();
        if (lines <= 50) {
            return 85;
        }
        if (lines <= 250) {
            return 75;
        }
        if (lines <= BIG_DIFF_LINES) {
            return 60;
        }
        return 45;
    }

    /** The highest detection confidence among the blocking findings, or 60 if there are none. */
    private int strongestDetection(AiReviewRequest request) {
        return request.findings().stream()
                .map(SavedFinding::finding)
                .filter(finding -> finding.severity().isBlocking())
                .mapToInt(Finding::confidence)
                .max()
                .orElse(60);
    }

    /**
     * The paragraph at the top of the review: what was looked at, what was found, and
     * the call, in that order.
     */
    private String summary(AiReviewRequest request, AiVerdict verdict, int annotated) {
        PullRequestFacts pullRequest = request.pullRequest();
        ScoreCard scores = request.scores();
        StringBuilder text = new StringBuilder();

        text.append("A %s change - %+d/-%d over %d analysed file(s)".formatted(
                pullRequest.sizeBand(), pullRequest.additions(), pullRequest.deletions(),
                request.filesAnalysed()));
        if (pullRequest.commitsCount() > 1) {
            text.append(", %d commits".formatted(pullRequest.commitsCount()));
        }
        text.append(". ");

        if (scores.total() == 0) {
            text.append("Nothing matched, across all four dimensions. ");
            if (pullRequest.changedLines() > BIG_DIFF_LINES) {
                text.append("On a diff this size that mostly means the rules had no strong "
                        + "opinion rather than that the change is right - it is not a "
                        + "substitute for someone reading the design. ");
            }
        } else {
            FindingCategory weakest = weakest(scores);
            text.append("%d issue(s), the worst of them %s, and the weakest dimension is %s at %d/100. "
                    .formatted(scores.total(),
                            worstSeverity(scores).getLabel().toLowerCase(),
                            weakest.getLabel().toLowerCase(),
                            dimension(scores, weakest)));
            if (scores.securityFindings() > 0) {
                text.append("%d of them are security findings, which is where to start. "
                        .formatted(scores.securityFindings()));
            }
            if (request.suppressedCount() > 0) {
                text.append("A further %d were suppressed by the reporting limits, so the real count is higher. "
                        .formatted(request.suppressedCount()));
            }
        }

        text.append("Overall %d/100. ".formatted(scores.overall()));
        text.append(verdict.getLabel()).append(" - ").append(reason(request, verdict));

        if (annotated > 0 && annotated < scores.total()) {
            text.append(" Explanations are attached to the %d worst findings.".formatted(annotated));
        }
        return text.toString();
    }

    /** The one clause that says why this verdict and not the next one along. */
    private String reason(AiReviewRequest request, AiVerdict verdict) {
        ScoreCard scores = request.scores();
        return switch (verdict) {
            case REQUEST_CHANGES -> scores.critical() > 0
                    ? "%d critical finding(s) should be resolved before this merges."
                            .formatted(scores.critical())
                    : "at %d/100 the problems are spread widely enough that this wants another pass "
                            .formatted(scores.overall())
                            + "rather than line-by-line fixes.";
            case COMMENT -> scores.high() > 0
                    ? "%d high-severity finding(s) are worth resolving, but none of them block the merge."
                            .formatted(scores.high())
                    : "nothing here blocks, but at %d/100 there is more than a nit or two."
                            .formatted(scores.overall());
            case APPROVE -> request.hasFindings()
                    ? "everything found is medium or below, so it can merge and be tidied afterwards."
                    : "nothing found that warrants holding the merge.";
        };
    }

    /**
     * What the pull request does well, derived entirely from what did <em>not</em> match.
     *
     * <p>The honest constraint on a reviewer that has not read the code: it cannot praise
     * a design. What it can do is name the specific families of problem that were looked
     * for and not found, which is information rather than flattery - and it is the reason
     * a clean security run says "none of the fifteen security checks matched" instead of
     * "good security practices".
     */
    private List<String> strengths(AiReviewRequest request) {
        List<String> strengths = new ArrayList<>();
        ScoreCard scores = request.scores();
        PullRequestFacts pullRequest = request.pullRequest();

        if (scores.securityFindings() == 0 && request.filesAnalysed() > 0) {
            strengths.add(("No security findings - none of the %d security checks matched: no "
                    + "credentials in source, no string-built SQL, no weak crypto, no disabled "
                    + "TLS verification.").formatted(securityRuleCount));
        }
        if (request.hasFindings() && scores.critical() == 0 && scores.high() == 0) {
            strengths.add("Nothing blocking - every finding is medium or below, so none of them "
                    + "need to hold up the merge.");
        }
        for (FindingCategory category : FindingCategory.values()) {
            if (strengths.size() >= MAX_STRENGTHS) {
                break;
            }
            if (category != FindingCategory.SECURITY && dimension(scores, category) == 100) {
                strengths.add("Clean on %s - no %s rule matched anywhere in the diff."
                        .formatted(category.getLabel().toLowerCase(), category.getLabel().toLowerCase()));
            }
        }
        if (strengths.size() < MAX_STRENGTHS && pullRequest.changedLines() > 0
                && pullRequest.changedLines() <= 250) {
            strengths.add(("Reviewable size - %d changed line(s). Diff size is the strongest single "
                    + "predictor of whether a review catches anything.")
                    .formatted(pullRequest.changedLines()));
        }
        if (strengths.size() < MAX_STRENGTHS && pullRequest.hasDescription()) {
            strengths.add("The description is filled in, which is what lets a reviewer check the "
                    + "change against its intent rather than inferring the intent from the change.");
        }
        return strengths.size() > MAX_STRENGTHS ? strengths.subList(0, MAX_STRENGTHS) : strengths;
    }

    /**
     * The things actually worth raising: the worst findings, grouped by rule, plus the
     * structural observations that are not findings at all.
     *
     * <p>Grouped rather than listed one per line because a rule that fired eleven times
     * is one conversation, not eleven - and listing it eleven times pushes the other
     * three problems off the end of what anybody reads.
     */
    private List<String> concerns(AiReviewRequest request) {
        List<String> concerns = new ArrayList<>();
        ScoreCard scores = request.scores();
        PullRequestFacts pullRequest = request.pullRequest();

        for (Group group : groupByRule(request)) {
            if (concerns.size() >= MAX_CONCERNS - 1) {
                break;
            }
            concerns.add(describe(group));
        }

        if (scores.total() > TOO_MANY_FINDINGS && concerns.size() < MAX_CONCERNS) {
            concerns.add(("%d findings is more than anybody works through in one sitting - take them "
                    + "by severity rather than top to bottom.").formatted(scores.total()));
        }
        if (request.suppressedCount() > 0 && concerns.size() < MAX_CONCERNS) {
            concerns.add(("The list is capped: %d further finding(s) were suppressed by the reporting "
                    + "limits, so what you see is the worst of it and not all of it.")
                    .formatted(request.suppressedCount()));
        }
        if (pullRequest.changedLines() > BIG_DIFF_LINES && concerns.size() < MAX_CONCERNS) {
            concerns.add(("At %d changed lines this is past the size where review quality drops off "
                    + "sharply. Splitting it would get better feedback than reviewing it whole.")
                    .formatted(pullRequest.changedLines()));
        }
        if (!pullRequest.hasDescription() && concerns.size() < MAX_CONCERNS) {
            concerns.add("No description, so a reviewer has to infer what this is for from the diff. "
                    + "That is how a change that works but solves the wrong problem gets approved.");
        }
        return concerns;
    }

    /** One bullet for one rule: severity, what it is, how many, and where to start. */
    private String describe(Group group) {
        String where = group.firstLocation();
        if (group.count() == 1) {
            return where.isEmpty()
                    ? "%s: %s".formatted(group.severity().getLabel(), group.title())
                    : "%s: %s (%s)".formatted(group.severity().getLabel(), group.title(), where);
        }
        return "%s: %s - %d occurrence(s)%s".formatted(
                group.severity().getLabel(), group.title(), group.count(),
                where.isEmpty() ? "" : ", first at " + where);
    }

    /**
     * What to do, in the order to do it.
     *
     * <p>Ordering is the value here. The findings themselves each carry advice, and a
     * developer looking at forty of them needs to know which one to open first - which is
     * a judgement about the set rather than about any member of it.
     */
    private List<String> recommendations(AiReviewRequest request, int annotated) {
        List<String> recommendations = new ArrayList<>();
        ScoreCard scores = request.scores();

        if (hasCredentialFinding(request)) {
            recommendations.add("Rotate the flagged credential at its provider before you touch the "
                    + "source. Deleting it from the file leaves a working copy in the git history, "
                    + "and the history is as readable as the file was.");
        }
        if (scores.critical() > 0) {
            recommendations.add("Clear the %d critical finding(s) first - they are the ones this "
                    + "verdict rests on.".formatted(scores.critical()));
        }
        if (scores.high() > 0 && recommendations.size() < MAX_RECOMMENDATIONS) {
            recommendations.add(("Then the %d high-severity finding(s). Each one has an explanation "
                    + "and a suggested fix attached to it.").formatted(scores.high()));
        }

        FindingCategory weakest = weakest(scores);
        if (scores.total() > 0 && dimension(scores, weakest) < 100
                && recommendations.size() < MAX_RECOMMENDATIONS) {
            recommendations.add(advice(weakest, scores));
        }
        if (scores.total() == 0 && recommendations.size() < MAX_RECOMMENDATIONS) {
            recommendations.add("Nothing to fix from the analyser's side. Worth checking that the "
                    + "changed paths are covered by tests: these rules check patterns, not whether "
                    + "the change does what it was meant to.");
        }
        if (annotated > 0 && annotated < scores.total() && recommendations.size() < MAX_RECOMMENDATIONS) {
            recommendations.add(("Explanations were attached to the %d worst of %d findings. The rest "
                    + "keep their rule message and suggestion, which is enough to act on.")
                    .formatted(annotated, scores.total()));
        }
        return recommendations;
    }

    /** The one sentence that is specific to whichever dimension came out worst. */
    private String advice(FindingCategory weakest, ScoreCard scores) {
        return switch (weakest) {
            case SECURITY -> ("Security is the weakest dimension at %d/100. Those findings are the "
                    + "ones where being wrong costs more than the size of the mistake suggests.")
                    .formatted(scores.security());
            case PERFORMANCE -> ("Performance is the weakest dimension at %d/100. These are the "
                    + "findings that behave in review and then do not, because they scale with "
                    + "something that will grow.").formatted(scores.performance());
            case MAINTAINABILITY -> ("Maintainability is the weakest dimension at %d/100. Nothing "
                    + "there is broken, so fold it into the next change to these files rather than "
                    + "opening a cleanup pull request nobody reviews.")
                    .formatted(scores.maintainability());
            case QUALITY -> ("Code quality is the weakest dimension at %d/100 - mostly cases where "
                    + "the code works and still says something misleading, which is what costs the "
                    + "next reader time.").formatted(scores.quality());
        };
    }

    private boolean hasCredentialFinding(AiReviewRequest request) {
        return request.findings().stream()
                .anyMatch(saved -> CREDENTIAL_RULES.contains(saved.finding().ruleId()));
    }

    // --- Grouping ------------------------------------------------------------

    /**
     * One rule's findings, collapsed.
     *
     * @param firstLocation where to start reading, already formatted. Empty when the rule
     *                      is file-level and has no line to point at
     */
    private record Group(String ruleId, Severity severity, String title, int count, String firstLocation) {
    }

    /**
     * Groups the findings by rule, keeping worst-first order.
     *
     * <p>A {@link LinkedHashMap} because the iteration order <em>is</em> the priority
     * order - the first finding of each rule in {@link AiReviewRequest#worstFirst()}
     * decides where its group lands, so the group order is the severity order without a
     * second sort.
     */
    private List<Group> groupByRule(AiReviewRequest request) {
        Map<String, Group> groups = new LinkedHashMap<>();
        for (SavedFinding saved : request.worstFirst()) {
            Finding finding = saved.finding();
            Group existing = groups.get(finding.ruleId());
            if (existing == null) {
                groups.put(finding.ruleId(), new Group(finding.ruleId(), finding.severity(),
                        finding.title(), 1, location(finding)));
            } else {
                groups.put(finding.ruleId(), new Group(existing.ruleId(), existing.severity(),
                        existing.title(), existing.count() + 1, existing.firstLocation()));
            }
        }
        return List.copyOf(groups.values());
    }

    private static String location(Finding finding) {
        if (finding.filePath() == null || finding.filePath().isBlank()) {
            return "";
        }
        return finding.startLine() == null
                ? finding.filePath()
                : finding.filePath() + ":" + finding.startLine();
    }

    // --- Score helpers -------------------------------------------------------

    private static int dimension(ScoreCard scores, FindingCategory category) {
        return switch (category) {
            case QUALITY -> scores.quality();
            case SECURITY -> scores.security();
            case PERFORMANCE -> scores.performance();
            case MAINTAINABILITY -> scores.maintainability();
        };
    }

    /** Lowest dimension; ties go to the earlier category, which only happens at 100. */
    private static FindingCategory weakest(ScoreCard scores) {
        FindingCategory worst = FindingCategory.QUALITY;
        for (FindingCategory category : FindingCategory.values()) {
            if (dimension(scores, category) < dimension(scores, worst)) {
                worst = category;
            }
        }
        return worst;
    }

    /** The most severe level actually present, from the counts rather than the list. */
    private static Severity worstSeverity(ScoreCard scores) {
        if (scores.critical() > 0) {
            return Severity.CRITICAL;
        }
        if (scores.high() > 0) {
            return Severity.HIGH;
        }
        if (scores.medium() > 0) {
            return Severity.MEDIUM;
        }
        if (scores.low() > 0) {
            return Severity.LOW;
        }
        return Severity.INFO;
    }
}
