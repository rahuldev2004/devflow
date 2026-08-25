package com.devflow.analysis.rule.text;

import com.devflow.analysis.AnalysisRule;
import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * A file too large to navigate.
 *
 * <p>Reported once, at the top, because the file is the finding - there is no
 * particular line at fault. That also means the score penalty is paid once however
 * large the file gets, which is why severity rises with size instead.
 *
 * <p>Language-agnostic on purpose: this is the one structural check that needs no
 * parser at all, so it applies to the TypeScript and Python files in a change set as
 * well as the Java ones.
 */
@Component
public class LargeFileRule implements AnalysisRule {

    @Override
    public String id() {
        return "DF-MAINT-020";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.MAINTAINABILITY;
    }

    @Override
    public String description() {
        return "File longer than the configured limit";
    }

    @Override
    public List<Finding> apply(SourceFile file, RuleContext context) {
        int limit = context.properties().getMaxFileLines();
        int lines = file.lineCount();
        if (lines <= limit) {
            return List.of();
        }

        return List.of(Finding.builder()
                .ruleId(id())
                .category(category())
                .severity(lines > limit * 2 ? Severity.MEDIUM : Severity.LOW)
                .title("Split up " + fileName(file.path()))
                .message(("This file is %d lines long, against a limit of %d. Size is not the "
                        + "problem in itself - the problem is that nobody can hold it in mind, "
                        + "so changes get made in whichever part the author happened to be "
                        + "reading, and related logic drifts apart inside the same file.")
                        .formatted(lines, limit))
                .suggestion("Look for a group of methods that use the same subset of the fields - "
                        + "that group is a class with a name waiting to be given. Files this "
                        + "size usually split cleanly into two or three, and the split shows up "
                        + "as a drop in how often the file appears in unrelated commits.")
                .filePath(file.path())
                .startLine(1)
                .endLine(1)
                // No snippet: the first two lines of a large file are its package
                // declaration, which tells the reader nothing about the finding.
                .confidence(90)
                // Splitting a file is a day's work on a bad one; this number feeds a
                // "technical debt" total, so it has to be the real order of magnitude.
                .estimatedEffortMinutes(Math.min(480, 60 + (lines - limit) / 4))
                .build());
    }

    private static String fileName(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }
}
