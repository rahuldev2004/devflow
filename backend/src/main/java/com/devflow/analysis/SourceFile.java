package com.devflow.analysis;

import com.devflow.entity.FileChangeType;
import com.devflow.entity.Language;
import com.devflow.entity.PullRequestFile;

import java.util.List;
import java.util.UUID;

/**
 * One file, ready to be analysed.
 *
 * <p>A value type rather than the JPA entity on purpose. Rules run on a worker
 * thread outside any transaction, and handing them a managed entity would mean
 * every rule could accidentally trigger a lazy load - or, worse, a write. This
 * also makes a rule testable from a string literal, with no database anywhere in
 * the test.
 *
 * <p>{@code lines} is pre-split and one-based via {@link #line(int)}: compilers,
 * GitHub's diff view and every user-facing line number are one-based, and mixing
 * the two conventions inside the rules is how findings end up pointing one line
 * off.
 */
public record SourceFile(
        UUID fileId,
        String path,
        Language language,
        FileChangeType changeType,
        String content,
        List<String> lines,
        int additions,
        int deletions
) {

    /**
     * Builds an analysable view of a stored file.
     *
     * <p>{@code content} can legitimately be null - GitHub omits it for binaries,
     * for files above its own size limit, and for deletions - so callers must check
     * {@link #hasContent()} rather than assume.
     */
    public static SourceFile from(PullRequestFile file) {
        String content = file.getContent();
        return new SourceFile(
                file.getId(),
                file.getFilePath(),
                file.getLanguage() == null ? Language.OTHER : file.getLanguage(),
                file.getChangeType() == null ? FileChangeType.MODIFIED : file.getChangeType(),
                content,
                content == null ? List.of() : List.of(content.split("\n", -1)),
                file.getAdditions(),
                file.getDeletions()
        );
    }

    /** For tests and the demo seeder, which have a path and a string and nothing else. */
    public static SourceFile of(String path, String content) {
        return new SourceFile(
                null,
                path,
                Language.fromPath(path),
                FileChangeType.MODIFIED,
                content,
                content == null ? List.of() : List.of(content.split("\n", -1)),
                0,
                0
        );
    }

    public boolean hasContent() {
        return content != null && !content.isBlank();
    }

    public int lineCount() {
        return lines.size();
    }

    /** One-based, and empty rather than throwing for a line that does not exist. */
    public String line(int oneBasedLine) {
        if (oneBasedLine < 1 || oneBasedLine > lines.size()) {
            return "";
        }
        return lines.get(oneBasedLine - 1);
    }

    /**
     * The lines a finding points at, plus two either side.
     *
     * <p>Context is what makes a snippet reviewable: a single line reading
     * {@code query += input;} says nothing, the same line inside its loop says
     * everything. Capped at 25 lines so a finding spanning a 400-line method does
     * not carry the method with it into the database.
     */
    public String snippet(int startLine, int endLine) {
        int from = Math.max(1, startLine - 2);
        int to = Math.min(lines.size(), Math.max(endLine, startLine) + 2);
        if (to - from > 25) {
            to = from + 25;
        }

        StringBuilder out = new StringBuilder();
        for (int i = from; i <= to; i++) {
            out.append(i).append(": ").append(line(i)).append('\n');
        }
        return out.toString();
    }

    /** True when a real parser exists for this language - only Java today. */
    public boolean parseable() {
        return language.hasAstSupport() && hasContent();
    }

    /**
     * Whether this file is worth spending rules on at all.
     *
     * <p>A deletion has no content left to review, and generated or vendored paths
     * were already mapped to {@link Language#OTHER} by
     * {@link Language#fromPath(String)}.
     */
    public boolean analysable() {
        return hasContent()
                && changeType != FileChangeType.REMOVED
                && language.isAnalysable();
    }
}
