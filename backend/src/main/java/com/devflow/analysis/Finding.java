package com.devflow.analysis;

import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import lombok.Builder;

/**
 * What a rule produces: one issue, at one place, with advice.
 *
 * <p>Not an entity. A rule returns these and never touches the database - the
 * pipeline decides whether a finding becomes a {@code review_findings} row, a
 * {@code security_findings} row, or both. Keeping that decision out of the rules
 * is what lets a rule be tested by asserting on a list.
 *
 * <p>The security fields ({@link #cweId}, {@link #owaspCategory},
 * {@link #vulnerabilityType}, {@link #cvssScore}) are null for everything except
 * {@link FindingCategory#SECURITY}. A separate SecurityFinding type would avoid
 * the nulls but would also mean every rule collection, filter and cap in the
 * engine existed twice.
 */
@Builder
public record Finding(

        /** Stable id, e.g. {@code DF-SEC-001}. Used to suppress and to trend. */
        String ruleId,

        FindingCategory category,
        Severity severity,

        /** One line, imperative, no trailing period - it becomes a list heading. */
        String title,

        /** What is wrong here, specifically. */
        String message,

        /** What to do instead. Concrete enough to act on without a web search. */
        String suggestion,

        String filePath,
        Integer startLine,
        Integer endLine,

        /** The offending lines with two of context, from {@link SourceFile#snippet}. */
        String codeSnippet,

        /**
         * How sure the rule is, 0-100.
         *
         * <p>Heuristics are honest about this. A regex that saw
         * {@code AKIA...} is near-certain; one that saw a variable called
         * {@code password} being assigned may well have found a field name in a
         * test fixture. The UI sorts and filters on it, and the AI layer uses it
         * to decide how strongly to word an explanation.
         */
        int confidence,

        /** Rough minutes to fix, for the "technical debt" number on the dashboard. */
        int estimatedEffortMinutes,

        // --- Security-only ---------------------------------------------------

        String cweId,
        String owaspCategory,
        String vulnerabilityType,
        Double cvssScore
) {

    /**
     * Guards the invariants the database also enforces, but at the point where the
     * mistake was made rather than three layers later in a constraint violation.
     */
    public Finding {
        if (ruleId == null || ruleId.isBlank()) {
            throw new IllegalArgumentException("A finding needs a ruleId");
        }
        if (category == null || severity == null) {
            throw new IllegalArgumentException(ruleId + ": category and severity are required");
        }
        confidence = Math.clamp(confidence, 1, 100);
        estimatedEffortMinutes = Math.max(0, estimatedEffortMinutes);
    }

    public boolean isSecurity() {
        return category == FindingCategory.SECURITY;
    }

    /**
     * Identity for de-duplication: the same rule firing at the same place is the
     * same finding, whatever the message says.
     *
     * <p>Needed because rules overlap by design - an SQL concatenation inside a
     * loop is found by both the injection rule and the query-in-loop rule - and
     * because re-analysis after a push must not double up findings that were
     * already there.
     */
    public String fingerprint() {
        return ruleId + '@' + filePath + ':' + (startLine == null ? 0 : startLine);
    }
}
