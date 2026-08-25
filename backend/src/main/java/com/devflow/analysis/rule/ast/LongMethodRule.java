package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.CallableDeclaration;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A method that is too long to hold in your head at once.
 *
 * <p>Length is a proxy, not the defect - a 90-line switch over an enum is easier to
 * read than three 30-line methods that pass state between them. So the message says
 * what the length usually indicates and leaves the judgement with the author, and
 * the severity rises only when the method is far past the threshold rather than a
 * few lines over it.
 */
@Component
public class LongMethodRule extends AbstractAstRule {

    @Override
    public String id() {
        return "DF-QUAL-010";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.QUALITY;
    }

    @Override
    public String description() {
        return "Method longer than the configured limit";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        int limit = context.properties().getMaxMethodLines();
        List<Finding> findings = new ArrayList<>();

        for (CallableDeclaration<?> declaration : unit.findAll(CallableDeclaration.class)) {
            int lines = lineSpan(declaration);
            if (lines <= limit) {
                // Also covers the unknown-range case (0): a method the parser could
                // not place is not evidence of anything.
                continue;
            }

            // Twice the limit is where "slightly long" stops being a fair description.
            Severity severity = lines > limit * 2 ? Severity.MEDIUM : Severity.LOW;

            findings.add(findingAt(file, declaration, severity,
                    "Split up " + signature(declaration),
                    ("%s is %d lines long, against a limit of %d. Long methods are hard to "
                            + "test in isolation because you cannot reach the middle without "
                            + "going through the beginning, and hard to review because the "
                            + "reader has to hold every earlier line in mind to judge the next.")
                            .formatted(signature(declaration), lines, limit),
                    "Look for a run of lines that shares a purpose and give it a name. If the "
                            + "method reads as \"validate, then transform, then persist\", those "
                            + "are three methods and this one becomes the three calls.",
                    // Length is measured, not inferred; whether it is a problem is
                    // the judgement, which is what keeps this below certainty.
                    85,
                    // Roughly a minute per line over, floored at a quarter of an hour.
                    Math.max(15, (lines - limit) / 2)));
        }
        return findings;
    }
}
