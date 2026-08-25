package com.devflow.analysis.rule.text;

import com.devflow.analysis.AnalysisRule;
import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The same block of code in two places (blueprint section 8).
 *
 * <p>The only rule here that cannot work one file at a time, which shapes everything
 * about it. A duplicate is a relationship between two locations, so the rule needs the
 * whole change set - {@link RuleContext#files()} - and it needs an index over it that
 * is built once rather than once per file. That is what {@link RuleContext#shared} is
 * for; without it the engine's file-at-a-time loop would turn a linear pass into a
 * quadratic one.
 *
 * <p><b>Normalisation is the whole rule.</b> Comparing raw text finds almost nothing,
 * because the second copy of a block is never byte-identical - the indentation differs,
 * a line got wrapped, a blank line was added. So each line is trimmed, its internal
 * whitespace collapsed, and lines that carry no logic are dropped entirely before
 * comparison. Dropping the braces and the blank lines is what lets the rule see through
 * reformatting; keeping the identifiers is what stops it from matching every getter in
 * the codebase.
 *
 * <p><b>Hashes are candidates, not answers.</b> Blocks are indexed by a 64-bit hash so
 * the index stays small, and every candidate match is then verified line by line
 * against the real text. A hash collision reported as duplicate code would be a finding
 * pointing at two unrelated blocks, which is worse than missing the duplicate.
 *
 * <p>Test files are excluded on both sides. Two tests with the same six-line arrange
 * block is how tests are supposed to read, and including them would make this rule's
 * output mostly noise.
 */
@Component
public class DuplicateBlockRule implements AnalysisRule {

    private static final String INDEX_KEY = "duplicate-block-index";

    /**
     * Paths whose duplication is not a defect.
     *
     * <p>Deliberately a local copy rather than something shared with the pattern rule
     * catalogue: the two lists answer different questions - "should this rule report
     * here" versus "is a secret in this path a real secret" - and tying them together
     * would mean a change made for one silently retunes the other.
     */
    private static final Pattern TEST_PATH = Pattern.compile(
            "(?i)(?:^|/)(?:test|tests|spec|specs|__tests__|fixtures?|generated)s?/"
                    + "|(?:Test|Tests|Spec|IT)\\.\\w+$|\\.(?:test|spec)\\.[jt]sx?$");

    /**
     * Lines that carry no logic and must not count towards a block.
     *
     * <p>A "duplicate" made of six closing braces is not a duplicate, and leaving
     * these in would also break the see-through-reformatting property: two copies of
     * the same code with the braces on different lines would stop matching.
     */
    private static final Set<String> STRUCTURAL = Set.of(
            "{", "}", "};", "});", ")", ");", "]", "],", "})", "} else {", "else {",
            "else", "try {", "do {", "break;", "continue;", "return;", "end", "fi", "done",
            "*/", "/*", "public:", "private:", "protected:");

    private static final Pattern COMMENT_LINE = Pattern.compile("^\\s*(?://|#|\\*|/\\*|--|;;)");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    @Override
    public String id() {
        return "DF-QUAL-020";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.QUALITY;
    }

    @Override
    public String description() {
        return "Block of code duplicated elsewhere";
    }

    @Override
    public boolean supports(SourceFile file) {
        return file.analysable() && !TEST_PATH.matcher(file.path()).find();
    }

    @Override
    public List<Finding> apply(SourceFile file, RuleContext context) {
        int size = Math.max(3, context.properties().getMinDuplicateBlockLines());
        Index index = context.shared(INDEX_KEY, () -> buildIndex(context, size));

        List<Line> own = index.byPath().get(file.path());
        if (own == null || own.size() < size) {
            return List.of();
        }

        List<Finding> findings = new ArrayList<>();
        int start = 0;
        while (start + size <= own.size()) {
            List<Occurrence> twins = twinsOf(index, own, start, size, file.path());
            if (twins.isEmpty()) {
                start++;
                continue;
            }

            int extent = extentOf(index, own, start, size, twins);
            findings.add(report(file, own, start, extent, twins));

            // Past the whole matched run, not just past this window. A thirty-line
            // duplicate otherwise reports twenty-five times, once per window that
            // slides across it, and every one of them says the same thing.
            start += extent;
        }
        return findings;
    }

    // --- Matching ------------------------------------------------------------

    /** Other places the block at {@code start} appears, verified line by line. */
    private static List<Occurrence> twinsOf(Index index, List<Line> own, int start, int size,
                                            String path) {
        List<Occurrence> candidates = index.byHash().get(hash(own, start, size));
        if (candidates == null || candidates.size() < 2) {
            return List.of();
        }

        List<Occurrence> twins = new ArrayList<>();
        for (Occurrence candidate : candidates) {
            if (candidate.path().equals(path) && candidate.index() == start) {
                continue;
            }
            if (sameText(index, own, start, size, candidate)) {
                twins.add(candidate);
            }
        }
        return twins;
    }

    /**
     * How far the match extends past the minimum window.
     *
     * <p>Reporting "6 duplicated lines" for a block that is really 40 understates the
     * problem by a factor of seven, and the reader can see the real extent, so the
     * finding has to as well. Grown against every twin at once: the run is only as
     * long as the shortest agreement.
     */
    private static int extentOf(Index index, List<Line> own, int start, int size,
                                List<Occurrence> twins) {
        int extent = size;
        while (start + extent < own.size()) {
            int next = extent + 1;
            boolean allAgree = true;
            for (Occurrence twin : twins) {
                if (!sameText(index, own, start, next, twin)) {
                    allAgree = false;
                    break;
                }
            }
            if (!allAgree) {
                break;
            }
            extent = next;
        }
        return extent;
    }

    /** Whether a candidate really holds the same normalised lines. */
    private static boolean sameText(Index index, List<Line> own, int start, int size,
                                    Occurrence candidate) {
        List<Line> other = index.byPath().get(candidate.path());
        if (other == null || candidate.index() + size > other.size()) {
            return false;
        }
        for (int offset = 0; offset < size; offset++) {
            if (!own.get(start + offset).text().equals(other.get(candidate.index() + offset).text())) {
                return false;
            }
        }
        return true;
    }

    // --- Reporting -----------------------------------------------------------

    private Finding report(SourceFile file, List<Line> own, int start, int extent,
                           List<Occurrence> twins) {
        int startLine = own.get(start).number();
        int endLine = own.get(start + extent - 1).number();

        Set<String> locations = new LinkedHashSet<>();
        for (Occurrence twin : twins) {
            locations.add(twin.path() + ":" + twin.line());
            if (locations.size() >= 4) {
                break;
            }
        }

        boolean widespread = twins.size() > 1 || extent >= 20;
        return Finding.builder()
                .ruleId(id())
                .category(category())
                .severity(widespread ? Severity.MEDIUM : Severity.LOW)
                .title("Extract the block duplicated at " + String.join(", ", locations))
                .message(("These %d lines also appear at %s. Duplicated logic does not stay "
                        + "duplicated: the next bug fix lands in one copy, and the other keeps "
                        + "the old behaviour without anything failing to say so. The copies "
                        + "were compared with indentation and formatting normalised away, so "
                        + "they are the same code even if they no longer look identical.")
                        .formatted(extent, String.join(", ", locations)))
                .suggestion("Pull the block into one method and call it from both places. If the "
                        + "copies differ in a value or two, those differences are its "
                        + "parameters; if they differ in a step in the middle, that step is the "
                        + "part to pass in. Where the copies sit in unrelated classes, the "
                        + "shared method usually belongs on the type they both operate on.")
                .filePath(file.path())
                .startLine(startLine)
                .endLine(endLine)
                .codeSnippet(file.snippet(startLine, endLine))
                // Verified against the real text rather than trusted from a hash, so
                // the match itself is certain; the judgement is whether these two
                // copies are the same idea or a coincidence of shape.
                .confidence(80)
                // Roughly two minutes per duplicated line, plus the call sites.
                .estimatedEffortMinutes(Math.min(180, 15 + extent * 2))
                .build();
    }

    // --- Index ---------------------------------------------------------------

    /**
     * Every block in the change set, by hash, built once per run.
     *
     * <p>Only blocks with real content are indexed. A window whose normalised text is
     * under eighty characters is six near-empty lines, and matching those produces
     * findings nobody can act on.
     */
    private static Index buildIndex(RuleContext context, int size) {
        Map<String, List<Line>> byPath = new HashMap<>();
        Map<Long, List<Occurrence>> byHash = new HashMap<>();

        for (SourceFile file : context.files()) {
            if (!file.analysable() || TEST_PATH.matcher(file.path()).find()) {
                continue;
            }
            List<Line> lines = significantLines(file);
            if (lines.size() < size) {
                continue;
            }
            byPath.put(file.path(), lines);

            for (int start = 0; start + size <= lines.size(); start++) {
                if (contentLength(lines, start, size) < 80) {
                    continue;
                }
                byHash.computeIfAbsent(hash(lines, start, size), ignored -> new ArrayList<>())
                        .add(new Occurrence(file.path(), start, lines.get(start).number()));
            }
        }
        return new Index(byPath, byHash);
    }

    /** The lines that carry logic, normalised, with their original line numbers kept. */
    private static List<Line> significantLines(SourceFile file) {
        List<Line> lines = new ArrayList<>();
        for (int number = 1; number <= file.lineCount(); number++) {
            String raw = file.line(number);
            if (COMMENT_LINE.matcher(raw).find()) {
                continue;
            }
            String text = WHITESPACE.matcher(raw.trim()).replaceAll(" ");
            if (text.length() < 4 || STRUCTURAL.contains(text)) {
                continue;
            }
            lines.add(new Line(number, text));
        }
        return lines;
    }

    private static int contentLength(List<Line> lines, int start, int size) {
        int length = 0;
        for (int offset = 0; offset < size; offset++) {
            length += lines.get(start + offset).text().length();
        }
        return length;
    }

    /**
     * 64-bit FNV-1a over the normalised block.
     *
     * <p>{@code String.hashCode} is 32 bits, which collides often enough to matter
     * across thousands of windows. Collisions are still possible here and are handled
     * by verification rather than by hoping.
     */
    private static long hash(List<Line> lines, int start, int size) {
        long hash = 0xcbf29ce484222325L;
        for (int offset = 0; offset < size; offset++) {
            String text = lines.get(start + offset).text();
            for (int i = 0; i < text.length(); i++) {
                hash = (hash ^ text.charAt(i)) * 0x100000001b3L;
            }
            hash = (hash ^ '\n') * 0x100000001b3L;
        }
        return hash;
    }

    /** One normalised line, remembering where it came from. */
    private record Line(int number, String text) {
    }

    /** One indexed block: which file, which position in its significant-line list. */
    private record Occurrence(String path, int index, int line) {
    }

    /** The whole change set, indexed two ways. */
    private record Index(Map<String, List<Line>> byPath, Map<Long, List<Occurrence>> byHash) {
    }
}
