package com.devflow.ai;

/**
 * The AI reviewer's contribution to one finding.
 *
 * <p>Three fields because {@code review_findings} has three columns for this, and the
 * split between the first two is the whole design of the layer: the rule already said
 * what is wrong and what to do, so {@link #explanation} says why it matters and
 * {@link #suggestedFix} shows the fix as code.
 *
 * @param explanation goes to {@code ai_explanation}. Prose, no code
 * @param suggestedFix goes to {@code ai_suggested_fix}. The approach, followed by a
 *                     snippet when one exists. Null when the fix is a decision rather
 *                     than an edit
 * @param confidence goes to {@code ai_confidence}, 1-100. Not the rule's confidence:
 *                   this is the rule's confidence in the detection combined with the
 *                   catalog's confidence in the advice, because a reader asking "should
 *                   I act on this" is asking about both at once
 */
public record FindingAnnotation(String explanation, String suggestedFix, int confidence) {

    public FindingAnnotation {
        confidence = Math.clamp(confidence, 1, 100);
    }

    public boolean hasFix() {
        return suggestedFix != null && !suggestedFix.isBlank();
    }
}
