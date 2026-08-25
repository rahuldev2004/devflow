package com.devflow.analysis;

import com.devflow.config.AnalyzerProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Runs every rule over every analysable file and de-duplicates the result.
 *
 * <p>The glue that holds the rule collection together. Rules know nothing about each
 * other, nothing about how many findings the run produced in total, and nothing about
 * de-duplication - that separation is what makes a rule testable on one file with one
 * assertion, and it keeps {@link AnalysisRule} down to three methods.
 *
 * <p>The rules arrive as an injected {@code List}, so adding a rule is adding a
 * {@code @Component} and nothing else. There is no registry to forget to update,
 * which is the failure mode a registry always eventually has.
 *
 * <p>Three things belong here rather than in a rule, because a rule only ever sees
 * one file: the size limit, the two caps, and de-duplication.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RuleEngine {

    private final List<AnalysisRule> rules;
    private final AnalyzerProperties properties;

    /**
     * Analyses a change set.
     *
     * <p>Builds its own {@link RuleContext}, deliberately. The context carries the list
     * of files the cross-file rules compare against, and if the caller built it then
     * "the files in this run" and "the files the engine actually ran" would be two
     * separate judgements - so duplicate detection would keep comparing against a file
     * the engine had skipped for being too large.
     *
     * @param files every changed file in the pull request, analysable or not
     * @return the distinct findings, plus what was skipped and suppressed
     */
    public AnalysisResult analyze(List<SourceFile> files) {
        List<SourceFile> analysable = files.stream().filter(this::analysable).toList();

        // One context per run, never shared between them: JavaParser is not
        // thread-safe and the AST cache inside is a plain HashMap.
        RuleContext context = new RuleContext(properties, analysable);

        List<Finding> all = new ArrayList<>();
        Set<String> analysedPaths = new LinkedHashSet<>();
        int suppressedPerFile = 0;
        int linesAnalysed = 0;
        int fileCap = properties.getMaxFindingsPerFile();

        for (SourceFile file : analysable) {
            analysedPaths.add(file.path());
            linesAnalysed += file.lineCount();

            List<Finding> perFile = new ArrayList<>();
            for (AnalysisRule rule : rules) {
                try {
                    if (rule.supports(file)) {
                        perFile.addAll(rule.apply(file, context));
                    }
                } catch (Exception e) {
                    // Logged, not propagated. One broken rule must not stop the other
                    // forty-one: losing that rule's findings is bad, but failing the
                    // whole review - leaving the developer with nothing to act on -
                    // is worse. AnalysisRule documents that rules must not throw, and
                    // this is what enforces it.
                    log.error("Rule {} threw on {}: {}", rule.id(), file.path(), e.getMessage(), e);
                }
            }

            if (perFile.size() > fileCap) {
                suppressedPerFile += perFile.size() - fileCap;
                log.warn("{}: {} findings capped to {}", file.path(), perFile.size(), fileCap);
                all.addAll(perFile.subList(0, fileCap));
            } else {
                all.addAll(perFile);
            }
        }

        // De-duplicate before capping, so the cap counts distinct issues rather than
        // raw rule output. One finding reported by two overlapping rules should cost
        // one slot, not two.
        List<Finding> distinct = deduplicate(all);

        int reviewCap = properties.getMaxFindingsPerReview();
        int suppressedTotal = 0;
        if (distinct.size() > reviewCap) {
            suppressedTotal = distinct.size() - reviewCap;
            log.warn("Review capped: {} findings to {}", distinct.size(), reviewCap);
            distinct = List.copyOf(distinct.subList(0, reviewCap));
        }

        return new AnalysisResult(distinct, analysedPaths, linesAnalysed,
                suppressedPerFile, suppressedTotal);
    }

    /**
     * Whether this file is worth spending rules on.
     *
     * <p>The size half is not in {@link SourceFile#analysable()} because the limit is
     * configuration and {@code SourceFile} has no access to it. Keeping both halves in
     * one predicate here is what lets the file loop, the context and the
     * {@code analyzed} flag on {@code pull_request_files} all agree.
     *
     * <p>Size is measured in characters rather than bytes, which under-counts for
     * anything outside ASCII. Deliberate: {@code getBytes()} allocates a second copy of
     * a half-megabyte string purely to compare its length, and for a threshold whose
     * whole purpose is "this is not review material", the multi-byte fraction of a file
     * changes nothing.
     */
    private boolean analysable(SourceFile file) {
        if (!file.analysable()) {
            return false;
        }
        if (file.content().length() > properties.getMaxFileBytes()) {
            log.debug("Skipping {}: {} chars exceeds maxFileBytes {}",
                    file.path(), file.content().length(), properties.getMaxFileBytes());
            return false;
        }
        return true;
    }

    /**
     * Keeps the first occurrence of each {@link Finding#fingerprint()}.
     *
     * <p>Rules overlap by design: SQL built by concatenation inside a loop is found by
     * both the injection rule and the query-in-loop rule, and both are right. Order is
     * preserved so the finding list stays stable between runs on unchanged code, which
     * is what makes "three new findings" a meaningful thing to say.
     */
    private List<Finding> deduplicate(List<Finding> findings) {
        Set<String> seen = new LinkedHashSet<>();
        List<Finding> distinct = new ArrayList<>(findings.size());
        for (Finding finding : findings) {
            if (seen.add(finding.fingerprint())) {
                distinct.add(finding);
            }
        }
        if (distinct.size() < findings.size()) {
            log.debug("De-duplicated {} findings to {}", findings.size(), distinct.size());
        }
        return distinct;
    }

    /**
     * The outcome of a run.
     *
     * <p>{@code analysedPaths} is here so the pipeline can mark
     * {@link com.devflow.entity.PullRequestFile#isAnalyzed()} without re-deciding what
     * counts as analysable - the engine already made that call, and two copies of the
     * rule would eventually disagree.
     *
     * <p>The suppression counts go into the review summary. A developer looking at 300
     * findings needs to know whether the real number was 305 or 3000.
     */
    public record AnalysisResult(
            List<Finding> findings,
            Set<String> analysedPaths,
            int linesAnalysed,
            int suppressedPerFile,
            int suppressedTotal
    ) {

        public int filesAnalysed() {
            return analysedPaths.size();
        }

        public int suppressedCount() {
            return suppressedPerFile + suppressedTotal;
        }
    }
}
