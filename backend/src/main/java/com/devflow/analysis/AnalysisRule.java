package com.devflow.analysis;

import com.devflow.entity.FindingCategory;

import java.util.List;

/**
 * One check the analyser can perform (blueprint section 8).
 *
 * <p>Implementations are Spring beans, and the engine injects them as a
 * {@code List<AnalysisRule>}. Adding a rule therefore means adding one class and
 * nothing else - no registry to update, which is the registry that always gets
 * forgotten.
 *
 * <p>A rule must be a pure function of ({@code file}, {@code context}). No state
 * between calls, no ordering assumptions: the engine runs them in whatever order
 * Spring hands them over, and a run may be interleaved with others on separate
 * threads.
 */
public interface AnalysisRule {

    /** Stable identifier, e.g. {@code DF-SEC-001}. Never reused for another check. */
    String id();

    /** Which of the four scored dimensions this rule contributes to. */
    FindingCategory category();

    /** Short label for the rule list in settings. */
    String description();

    /**
     * Whether this rule has anything to say about this file.
     *
     * <p>Checked by the engine before {@link #apply}, so a rule can assume its own
     * preconditions inside {@code apply}. The default accepts any file with
     * content in a language worth reviewing; AST rules narrow it to parseable
     * files, and language-specific rules narrow it further.
     */
    default boolean supports(SourceFile file) {
        return file.analysable();
    }

    /**
     * Runs the check.
     *
     * <p>Returns an empty list rather than null. Must not throw: the engine catches
     * anyway, but a rule that throws on a file it declared it supports is a bug in
     * {@link #supports}, and swallowing it there hides that.
     */
    List<Finding> apply(SourceFile file, RuleContext context);
}
