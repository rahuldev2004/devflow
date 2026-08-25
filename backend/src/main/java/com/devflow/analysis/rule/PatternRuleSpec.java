package com.devflow.analysis.rule;

import com.devflow.entity.FindingCategory;
import com.devflow.entity.Language;
import com.devflow.entity.Severity;
import lombok.Builder;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A regex-driven check, expressed as data.
 *
 * <p>Roughly half the rules in blueprint section 8 are "this text in source code
 * is a problem" - a hardcoded AWS key, {@code MessageDigest.getInstance("MD5")},
 * {@code verify=False}. Written as classes they would be sixteen near-identical
 * files differing only in a pattern and a sentence. Written as specs they are a
 * readable table in {@link SecurityRuleCatalog}, and adding one is a five-line
 * diff that cannot get the plumbing wrong.
 *
 * <p>Structural checks - method length, nesting, complexity, a query inside a loop
 * - are not expressible this way and are separate classes over the syntax tree.
 * The dividing line is whether the check needs to know what the code <em>means</em>.
 */
@Builder
public record PatternRuleSpec(

        String ruleId,
        FindingCategory category,
        Severity severity,

        /** Rule-list label, e.g. "Hardcoded AWS access key". */
        String description,

        /** Finding heading. Imperative, no trailing period. */
        String title,

        /**
         * What is wrong. {@code %s} is substituted with the matched text, trimmed
         * and truncated - never the whole line, which for a secret would put the
         * secret itself in the finding.
         */
        String message,

        String suggestion,

        /** Any match fires the rule. */
        List<Pattern> patterns,

        /**
         * Checked against the matching line; a hit suppresses it.
         *
         * <p>This is what keeps the rule usable. {@code password = } fires on real
         * credentials and equally on {@code password = request.getPassword()}, and
         * a rule that cannot tell them apart gets switched off within a week.
         */
        List<Pattern> exclusions,

        /** Empty means every language. */
        Set<Language> languages,

        /**
         * Paths this rule ignores, matched against the whole path.
         *
         * <p>Mainly for the credential rules. Test fixtures are full of strings
         * like {@code password = "password123"} that are not secrets, and a
         * scanner that reports them trains people to dismiss the ones that are.
         */
        Pattern pathExclusion,

        /**
         * Whether a match inside a comment counts.
         *
         * <p>Differs by rule, and the difference matters: a commented-out
         * credential is still a leaked credential and still needs rotating, while
         * commented-out string concatenation into SQL executes nothing.
         */
        boolean includeComments,

        int confidence,
        int effortMinutes,

        /** Matches to report per file before the rest are folded into a count. */
        int maxMatchesPerFile,

        // --- Security metadata, null elsewhere -------------------------------

        String cweId,
        String owaspCategory,
        String vulnerabilityType,
        Double cvssScore
) {

    public PatternRuleSpec {
        if (patterns == null || patterns.isEmpty()) {
            throw new IllegalArgumentException(ruleId + " has no patterns");
        }
        exclusions = exclusions == null ? List.of() : exclusions;
        languages = languages == null ? Set.of() : languages;
        confidence = confidence == 0 ? 70 : confidence;
        effortMinutes = effortMinutes == 0 ? 15 : effortMinutes;
        maxMatchesPerFile = maxMatchesPerFile == 0 ? 8 : maxMatchesPerFile;
    }

    public boolean appliesTo(Language language) {
        return languages.isEmpty() || languages.contains(language);
    }

    public boolean appliesTo(String path) {
        return pathExclusion == null || path == null || !pathExclusion.matcher(path).find();
    }
}
