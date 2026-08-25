package com.devflow.config;

import com.devflow.entity.Severity;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Analyser thresholds and scoring weights ({@code devflow.analyzer}, blueprint
 * section 8).
 *
 * <p>Every number a rule compares against lives here rather than in the rule.
 * Teams disagree about what "too long" means, and a threshold buried in a
 * constant is one nobody can change without a rebuild.
 *
 * <p>The defaults are deliberately lenient. A first run that reports two hundred
 * findings on a normal pull request teaches people to ignore the tool, so the
 * thresholds sit at the point where a reviewer would actually comment.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "devflow.analyzer")
public class AnalyzerProperties {

    /** Statements in a method body before it is reported as too long. */
    private int maxMethodLines = 50;

    private int maxFileLines = 600;

    /** Nested blocks - if inside for inside if - before nesting is reported. */
    private int maxNestingDepth = 4;

    /** McCabe complexity: 1 + each branch point. Above ~12 the tests stop covering it. */
    private int maxCyclomaticComplexity = 12;

    private int maxMethodParameters = 5;

    /** Consecutive identical lines before a block counts as duplicated. */
    private int minDuplicateBlockLines = 6;

    /**
     * Injected collaborators before a class is doing too much. Eight is generous;
     * the point where a constructor stops fitting on a screen is roughly where a
     * class stops having one responsibility.
     */
    private int maxDependencies = 8;

    /** Characters per line. 140 fits a modern side-by-side diff; 200 does not. */
    private int maxLineLength = 160;

    /**
     * Cap on findings reported per file.
     *
     * <p>One badly formatted generated file can produce hundreds of identical
     * findings and bury everything else. Truncating is honest as long as it is
     * visible, so the run summary says how many were suppressed.
     */
    private int maxFindingsPerFile = 40;

    /** Cap on findings per run, for the same reason at a larger scale. */
    private int maxFindingsPerReview = 300;

    /**
     * Files bigger than this are skipped entirely. A megabyte of minified code is
     * not review material, and parsing it costs real time on a worker thread.
     */
    private int maxFileBytes = 512_000;

    private SeverityWeights severityWeights = new SeverityWeights();

    private ScoreWeights scoreWeights = new ScoreWeights();

    /**
     * Penalty applied to a dimension score per finding of each severity.
     *
     * <p>Weighted rather than counted so that one hardcoded credential moves the
     * security score further than twenty long lines move the quality score - which
     * is the difference between a score that means something and a bug count.
     */
    @Getter
    @Setter
    public static class SeverityWeights {

        private int critical = 25;
        private int high = 12;
        private int medium = 5;
        private int low = 2;

        /** Zero on purpose: informational findings are shown but never scored. */
        private int info = 0;

        public int forSeverity(Severity severity) {
            return switch (severity) {
                case CRITICAL -> critical;
                case HIGH -> high;
                case MEDIUM -> medium;
                case LOW -> low;
                case INFO -> info;
            };
        }
    }

    /**
     * How the four dimensions combine into the overall score.
     *
     * <p>Security is weighted highest because a leaked credential is not
     * negotiable in the way a long method is. The values do not have to sum to
     * anything - {@code ScoreCalculator} normalises by their total.
     */
    @Getter
    @Setter
    public static class ScoreWeights {

        private int quality = 25;
        private int security = 35;
        private int performance = 20;
        private int maintainability = 20;
    }
}
