package com.devflow.ai;

import com.devflow.analysis.PullRequestFacts;
import com.devflow.analysis.SavedFinding;
import com.devflow.analysis.ScoreCalculator;
import com.devflow.entity.Severity;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Everything an AI reviewer gets to see about one analysis run.
 *
 * <p>All values, no entities - the review may happen on a worker thread or inside an
 * HTTP call to a provider, and neither has a session open. It is also the exact set of
 * facts that goes into a prompt, which is worth being deliberate about: whatever is in
 * here is what leaves the building when the mode is {@code llm}. Diff content does, by
 * way of {@link com.devflow.analysis.Finding#codeSnippet()}; nothing else about the
 * repository does.
 *
 * @param reviewId the {@code code_reviews} row this belongs to
 * @param pullRequest what is being reviewed, as facts rather than an entity
 * @param findings every finding, with the row id needed to annotate it
 * @param scores the numbers already computed by {@link ScoreCalculator}, so the reviewer
 *               agrees with the dashboard instead of forming a second opinion
 */
public record AiReviewRequest(
        UUID reviewId,
        PullRequestFacts pullRequest,
        List<SavedFinding> findings,
        ScoreCalculator.ScoreCard scores,
        int filesAnalysed,
        int linesAnalysed,
        int suppressedCount
) {

    /**
     * Worst first, then by file and line.
     *
     * <p>Needed because the engine returns findings in file order - it walks the files
     * once and runs every rule on each - so the raw list has no relationship to
     * severity. Anything that caps the list must sort first, or the cap drops findings
     * by where they happen to live in the tree.
     */
    public List<SavedFinding> worstFirst() {
        return findings.stream()
                .sorted(Comparator
                        .<SavedFinding, Severity>comparing(saved -> saved.finding().severity())
                        .thenComparing(saved -> saved.finding().confidence(), Comparator.reverseOrder())
                        .thenComparing(saved -> path(saved))
                        .thenComparingInt(saved -> line(saved)))
                .toList();
    }

    public boolean hasFindings() {
        return findings != null && !findings.isEmpty();
    }

    private static String path(SavedFinding saved) {
        String path = saved.finding().filePath();
        return path == null ? "" : path;
    }

    private static int line(SavedFinding saved) {
        Integer start = saved.finding().startLine();
        return start == null ? 0 : start;
    }
}
