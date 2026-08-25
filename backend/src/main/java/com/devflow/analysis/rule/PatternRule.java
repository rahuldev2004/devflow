package com.devflow.analysis.rule;

import com.devflow.analysis.AnalysisRule;
import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs one {@link PatternRuleSpec} over a file, line by line.
 *
 * <p>Line-by-line rather than over the whole text, for two reasons: a finding needs
 * a line number to be actionable, and a regex over a 5 000-line string with
 * alternation and backtracking is where an analyser stops being fast.
 *
 * <p>Comment stripping is approximate and knowingly so. Getting it exactly right
 * needs a lexer per language, which is the thing this class exists to avoid; the
 * cost of being approximate is an occasional finding inside a comment, and the
 * rules where that would matter set {@code includeComments} instead.
 */
public class PatternRule implements AnalysisRule {

    /**
     * Line comments across the languages DevFlow sees. {@code #} covers Python,
     * Ruby, shell and YAML; {@code --} covers SQL.
     */
    private static final Pattern LINE_COMMENT = Pattern.compile("^\\s*(//|#|\\*|/\\*|--|<!--)");

    /** How much of a match is quoted back. Enough to recognise, not enough to leak. */
    private static final int MATCH_EXCERPT_LIMIT = 40;

    private final PatternRuleSpec spec;

    public PatternRule(PatternRuleSpec spec) {
        this.spec = spec;
    }

    @Override
    public String id() {
        return spec.ruleId();
    }

    @Override
    public FindingCategory category() {
        return spec.category();
    }

    @Override
    public String description() {
        return spec.description();
    }

    @Override
    public boolean supports(SourceFile file) {
        return file.analysable()
                && spec.appliesTo(file.language())
                && spec.appliesTo(file.path());
    }

    @Override
    public List<Finding> apply(SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();
        int suppressed = 0;

        for (int lineNumber = 1; lineNumber <= file.lineCount(); lineNumber++) {
            String line = file.line(lineNumber);
            if (line.isBlank() || line.length() > 2000) {
                // A 2 000-character line is minified or generated. Skipped rather
                // than matched: the regexes would hit repeatedly and none of it is
                // hand-written code anyone can fix.
                continue;
            }
            if (!spec.includeComments() && LINE_COMMENT.matcher(line).find()) {
                continue;
            }
            if (excluded(line)) {
                continue;
            }

            String match = firstMatch(line);
            if (match == null) {
                continue;
            }
            if (findings.size() >= spec.maxMatchesPerFile()) {
                suppressed++;
                continue;
            }
            findings.add(build(file, lineNumber, match));
        }

        if (suppressed > 0) {
            // Reported rather than dropped silently. "3 findings" when there were
            // 40 is worse than useless - it reads as a clean file.
            findings.add(overflowNote(file, suppressed));
        }
        return findings;
    }

    // --- Internals -----------------------------------------------------------

    private boolean excluded(String line) {
        for (Pattern exclusion : spec.exclusions()) {
            if (exclusion.matcher(line).find()) {
                return true;
            }
        }
        return false;
    }

    private String firstMatch(String line) {
        for (Pattern pattern : spec.patterns()) {
            Matcher matcher = pattern.matcher(line);
            if (matcher.find()) {
                // Group 1 when the pattern defines one, so a rule can point at the
                // interesting part - the algorithm name, not the whole call.
                return matcher.groupCount() >= 1 && matcher.group(1) != null
                        ? matcher.group(1)
                        : matcher.group();
            }
        }
        return null;
    }

    private Finding build(SourceFile file, int lineNumber, String match) {
        return Finding.builder()
                .ruleId(spec.ruleId())
                .category(spec.category())
                .severity(spec.severity())
                .title(spec.title())
                .message(spec.message().contains("%s")
                        ? spec.message().formatted(excerpt(match))
                        : spec.message())
                .suggestion(spec.suggestion())
                .filePath(file.path())
                .startLine(lineNumber)
                .endLine(lineNumber)
                .codeSnippet(file.snippet(lineNumber, lineNumber))
                .confidence(spec.confidence())
                .estimatedEffortMinutes(spec.effortMinutes())
                .cweId(spec.cweId())
                .owaspCategory(spec.owaspCategory())
                .vulnerabilityType(spec.vulnerabilityType())
                .cvssScore(spec.cvssScore())
                .build();
    }

    /**
     * The "and {@code n} more" finding.
     *
     * <p>INFO severity so it does not affect the score - it is bookkeeping about
     * the run, not a defect in the code.
     */
    private Finding overflowNote(SourceFile file, int suppressed) {
        return Finding.builder()
                .ruleId(spec.ruleId() + "-OVERFLOW")
                .category(spec.category())
                .severity(com.devflow.entity.Severity.INFO)
                .title(spec.title() + ": " + suppressed + " more occurrence(s)")
                .message(("%s matched %d further time(s) in this file, not listed "
                        + "individually. Fixing the pattern once usually fixes all of them.")
                        .formatted(spec.description(), suppressed))
                .suggestion("Review the whole file for this pattern rather than the listed lines only.")
                .filePath(file.path())
                .startLine(1)
                .endLine(1)
                .confidence(100)
                .estimatedEffortMinutes(suppressed * spec.effortMinutes())
                .build();
    }

    private static String excerpt(String match) {
        String trimmed = match.trim();
        if (trimmed.length() <= MATCH_EXCERPT_LIMIT) {
            return trimmed;
        }
        return trimmed.substring(0, MATCH_EXCERPT_LIMIT) + "...";
    }
}
