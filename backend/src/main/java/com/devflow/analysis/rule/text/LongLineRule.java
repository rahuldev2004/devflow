package com.devflow.analysis.rule.text;

import com.devflow.analysis.AnalysisRule;
import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Lines too long to read in a side-by-side diff.
 *
 * <p>This is a review-tooling problem more than a style one. A reviewer looking at a
 * 240-character line in a split diff sees the first 90 characters of it, and the part
 * that changed is usually not in that 90.
 *
 * <p>Reported once per file, at the first offending line, with a count. Twelve long
 * lines in a file is one habit, and twelve findings about it would push everything
 * else off the page - the caps in {@code AnalyzerProperties} exist precisely because
 * rules like this one can flood a review.
 *
 * <p>Two exemptions worth stating, because both would otherwise dominate the results:
 * a line whose length is one unbreakable token - a URL, a base64 blob, an import path -
 * cannot be wrapped, and neither can a long string literal without changing what it
 * contains.
 */
@Component
public class LongLineRule implements AnalysisRule {

    /**
     * Lines whose length is a single thing that cannot be broken.
     *
     * <p>A 300-character import path or data URI is not a formatting choice, and
     * telling the author to wrap it is advice they cannot take.
     */
    private static final Pattern UNBREAKABLE = Pattern.compile(
            "(?i)https?://\\S{40,}|data:[a-z]+/[a-z0-9.+-]+;base64,|[A-Za-z0-9+/]{80,}={0,2}"
                    + "|^\\s*(?:import|from|#include|using|require)\\b|^\\s*[\"']?[\\w.$/-]{100,}");

    @Override
    public String id() {
        return "DF-MAINT-021";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.MAINTAINABILITY;
    }

    @Override
    public String description() {
        return "Line longer than the configured limit";
    }

    @Override
    public List<Finding> apply(SourceFile file, RuleContext context) {
        int limit = context.properties().getMaxLineLength();

        int count = 0;
        int longest = 0;
        int firstLine = 0;

        for (int number = 1; number <= file.lineCount(); number++) {
            String line = file.line(number);
            if (line.length() <= limit || UNBREAKABLE.matcher(line).find()) {
                continue;
            }
            count++;
            longest = Math.max(longest, line.length());
            if (firstLine == 0) {
                firstLine = number;
            }
        }

        if (firstLine == 0) {
            return List.of();
        }

        return List.of(Finding.builder()
                .ruleId(id())
                .category(category())
                .severity(Severity.LOW)
                .title(count == 1 ? "Wrap this line" : "Wrap the " + count + " long lines here")
                .message(("%s in this file %s the %d-character limit, the longest at %d "
                        + "characters. In a side-by-side diff a reviewer sees the first ninety "
                        + "or so characters of a line, and on a line this long the part that "
                        + "changed is usually past that point.")
                        .formatted(count == 1 ? "One line" : count + " lines",
                                count == 1 ? "exceeds" : "exceed", limit, longest))
                .suggestion("Break at the operators and argument boundaries rather than at the "
                        + "column - a wrapped chain of calls, one per line, reads better than a "
                        + "line split at 160. Lines this long are often a nested expression that "
                        + "wants a named local anyway. URLs, base64 and import paths are already "
                        + "excluded, so nothing reported here is unbreakable.")
                .filePath(file.path())
                .startLine(firstLine)
                .endLine(firstLine)
                .codeSnippet(file.snippet(firstLine, firstLine))
                .confidence(95)
                .estimatedEffortMinutes(Math.max(2, count))
                .build());
    }
}
