package com.devflow.analysis;

import com.devflow.config.AnalyzerProperties;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Turns a list of findings into the numbers on the dashboard (blueprint sections 5
 * and 10).
 *
 * <p>Each dimension starts at 100 and loses {@code severityWeights.forSeverity} per
 * finding in that category, clamped at zero. Subtractive rather than a ratio because
 * a ratio needs a denominator, and there is no honest one: "findings per hundred
 * lines" rewards writing more code, and "findings per file" rewards splitting files.
 * A penalty per issue is the only measure that says the same thing about the same
 * defect regardless of what surrounds it.
 *
 * <p>The consequence is that the scale is not linear in badness - the difference
 * between 40 and 20 is four critical findings, and the difference between 20 and 0 is
 * also four. That is fine. Everything below about 50 means the same thing to a
 * reviewer, and the top of the range is where the resolution needs to be.
 *
 * <p>Stateless, so one bean serves every worker thread.
 */
@Component
@RequiredArgsConstructor
public class ScoreCalculator {

    private final AnalyzerProperties properties;

    /**
     * Scores and counts for one review.
     *
     * <p>Both come out of the same pass because the review row and the pull request
     * row need both, and two passes would be two places that could disagree about
     * what counts as critical.
     */
    public record ScoreCard(
            int quality,
            int security,
            int performance,
            int maintainability,
            int overall,
            int total,
            int critical,
            int high,
            int medium,
            int low,
            int info,
            int securityFindings
    ) {

        /** Nothing found: every dimension perfect. Also the score for an empty diff. */
        public static ScoreCard clean() {
            return new ScoreCard(100, 100, 100, 100, 100, 0, 0, 0, 0, 0, 0, 0);
        }

        /** True when something in here should stop the merge. */
        public boolean hasBlockingFindings() {
            return critical > 0 || high > 0;
        }
    }

    /**
     * Scores a finding list.
     *
     * @param findings every distinct finding from the run; may be empty
     * @return the four dimension scores, the weighted overall, and the tallies
     */
    public ScoreCard score(List<Finding> findings) {
        if (findings == null || findings.isEmpty()) {
            return ScoreCard.clean();
        }

        Map<FindingCategory, Integer> penalties = new EnumMap<>(FindingCategory.class);
        Map<Severity, Integer> counts = new EnumMap<>(Severity.class);
        for (FindingCategory category : FindingCategory.values()) {
            penalties.put(category, 0);
        }
        for (Severity severity : Severity.values()) {
            counts.put(severity, 0);
        }

        AnalyzerProperties.SeverityWeights weights = properties.getSeverityWeights();
        int securityFindings = 0;

        for (Finding finding : findings) {
            penalties.merge(finding.category(), weights.forSeverity(finding.severity()), Integer::sum);
            counts.merge(finding.severity(), 1, Integer::sum);
            if (finding.isSecurity()) {
                securityFindings++;
            }
        }

        int quality = dimension(penalties.get(FindingCategory.QUALITY));
        int security = dimension(penalties.get(FindingCategory.SECURITY));
        int performance = dimension(penalties.get(FindingCategory.PERFORMANCE));
        int maintainability = dimension(penalties.get(FindingCategory.MAINTAINABILITY));

        return new ScoreCard(
                quality, security, performance, maintainability,
                overall(quality, security, performance, maintainability),
                findings.size(),
                counts.get(Severity.CRITICAL),
                counts.get(Severity.HIGH),
                counts.get(Severity.MEDIUM),
                counts.get(Severity.LOW),
                counts.get(Severity.INFO),
                securityFindings);
    }

    /**
     * How risky this pull request is to merge, 0-100, higher being riskier.
     *
     * <p>Two independent things make a change risky, and a score built on only one of
     * them is easy to game. The findings say how bad the code is; the size of the diff
     * says how much of it nobody will read carefully. A 900-line refactor with a clean
     * report is genuinely riskier than a two-line fix with a clean report, and a
     * reviewer's own instinct agrees - so the number should too.
     *
     * <p>Weighted 70/30 towards the findings, because a large tidy change is a normal
     * thing to do and should not be marked dangerous on size alone. The size term
     * saturates at 1000 changed lines: past that point the difference between "too big
     * to review" and "much too big to review" is not worth modelling.
     *
     * @param scores the finding-derived scores for the same review
     * @param changedLines additions plus deletions across the whole pull request
     */
    public int riskScore(ScoreCard scores, int changedLines) {
        int fromFindings = 100 - scores.overall();
        int fromSize = Math.clamp(changedLines / 10, 0, 100);
        return Math.clamp(Math.round(fromFindings * 0.7f + fromSize * 0.3f), 0, 100);
    }

    private int dimension(int penalty) {
        return Math.clamp(100 - penalty, 0, 100);
    }

    /**
     * The four dimensions combined, normalised by the configured weights.
     *
     * <p>Normalising rather than requiring the weights to sum to 100 means an operator
     * can raise the security weight without having to rebalance the other three, which
     * is the only way anybody actually edits numbers like these.
     */
    private int overall(int quality, int security, int performance, int maintainability) {
        AnalyzerProperties.ScoreWeights weights = properties.getScoreWeights();
        int total = weights.getQuality() + weights.getSecurity()
                + weights.getPerformance() + weights.getMaintainability();
        if (total <= 0) {
            // Misconfiguration - all four weights zeroed. A plain mean is a defensible
            // answer and keeps the review from failing over a config file.
            return Math.clamp((quality + security + performance + maintainability) / 4, 0, 100);
        }
        long weighted = (long) quality * weights.getQuality()
                + (long) security * weights.getSecurity()
                + (long) performance * weights.getPerformance()
                + (long) maintainability * weights.getMaintainability();
        return Math.clamp(Math.round((float) weighted / total), 0, 100);
    }
}
