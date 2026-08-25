package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.stmt.CatchClause;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A catch block that does nothing.
 *
 * <p>The tree is what makes this rule worth having over the text version: an empty
 * block spread over three lines, or one holding nothing but a comment, is invisible
 * to a regex and identical to the reader.
 *
 * <p>Two escape hatches, because a deliberately empty catch is a real thing. Naming
 * the variable {@code ignored} is the convention for it, and a comment inside the
 * block is the author saying why. Both are treated as the author having answered the
 * question this rule asks.
 */
@Component
public class EmptyCatchRule extends AbstractAstRule {

    @Override
    public String id() {
        return "DF-QUAL-012";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.QUALITY;
    }

    @Override
    public String description() {
        return "Empty catch block";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();

        for (CatchClause clause : unit.findAll(CatchClause.class)) {
            if (!clause.getBody().getStatements().isEmpty()) {
                continue;
            }
            if (deliberate(clause)) {
                continue;
            }

            String caught = clause.getParameter().getTypeAsString();
            findings.add(findingAt(file, clause, Severity.MEDIUM,
                    "Handle or log this " + caught,
                    ("This catch block is empty, so a %s here is discarded silently. The "
                            + "failure still happened - the program just carries on as though "
                            + "it had not, which turns one clear error into a wrong result "
                            + "somewhere further along.").formatted(caught),
                    "Log it with enough context to identify the request, rethrow it wrapped in "
                            + "something the caller can act on, or - if ignoring it really is "
                            + "correct - name the variable `ignored` and put the reason in a "
                            + "comment. The next reader cannot tell a deliberate empty catch "
                            + "from a forgotten one.",
                    92, 12));
        }
        return findings;
    }

    /**
     * Whether the author has already signalled that the emptiness is intended.
     *
     * <p>Comments are read off both the block and the clause: JavaParser attaches a
     * comment inside an empty block to the block itself, but one written above the
     * {@code catch} lands on the clause.
     */
    private static boolean deliberate(CatchClause clause) {
        String name = clause.getParameter().getNameAsString().toLowerCase(Locale.ROOT);
        if (name.startsWith("ignore") || name.equals("expected") || name.equals("unused")) {
            return true;
        }
        return clause.getBody().getComment().isPresent()
                || !clause.getBody().getAllContainedComments().isEmpty()
                || clause.getComment().isPresent();
    }
}
