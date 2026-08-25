package com.devflow.ai;

/**
 * What the reviewer knows about one rule beyond what the rule itself reports.
 *
 * <p>A rule already says what is wrong at a line and what to do about it. This adds
 * the two things a rule has no room for: why the issue matters, and what the fix
 * looks like as code. That division is the whole point of the AI layer in demo mode
 * - if the explanation only restated the finding, the review would be twice as long
 * and no more useful.
 *
 * @param impact the consequence, in a reviewer's words. Failure mode first, not a
 *               restatement of the pattern that matched
 * @param approach what to do, imperative and specific enough to act on
 * @param example a code shape to copy, usually before-and-after. Null when the fix
 *                is a decision rather than an edit - deleting dead code does not
 *                need a snippet
 * @param adviceConfidence how far this advice holds without human judgement, 0-100.
 *                Low is not a defect: whether a literal deserves to be a named
 *                constant genuinely depends on the code around it, and saying 95
 *                about that would be a lie that costs the reader their trust in the
 *                90s that are real
 */
public record RuleInsight(String impact, String approach, String example, int adviceConfidence) {

    public RuleInsight {
        if (impact == null || impact.isBlank()) {
            throw new IllegalArgumentException("An insight needs an impact");
        }
        if (approach == null || approach.isBlank()) {
            throw new IllegalArgumentException("An insight needs an approach");
        }
        adviceConfidence = Math.clamp(adviceConfidence, 1, 100);
    }

    /** Without an example. */
    public static RuleInsight of(String impact, String approach, int adviceConfidence) {
        return new RuleInsight(impact, approach, null, adviceConfidence);
    }

    /** With one. */
    public static RuleInsight of(String impact, String approach, String example, int adviceConfidence) {
        return new RuleInsight(impact, approach, example, adviceConfidence);
    }

    public boolean hasExample() {
        return example != null && !example.isBlank();
    }
}
