package com.devflow.analysis.rule.ast;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.SwitchStmt;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.stmt.WhileStmt;

/**
 * Control flow nested deeper than the configured limit.
 *
 * <p>
 * Depth is counted per method and reported once, at the deepest point.
 * Reporting
 * every nested statement would bury the file in findings that all describe the
 * same
 * shape.
 *
 * <p>
 * An {@code else if} chain is deliberately not counted as nesting.
 * Syntactically
 * it is an {@code IfStmt} inside an {@code IfStmt} and would rack up depth
 * quickly,
 * but it reads as a flat list of cases, which is the opposite of the problem
 * this
 * rule is about.
 */
@Component
public class DeepNestingRule extends AbstractAstRule {

    @Override
    public String id() {
        return "DF-QUAL-011";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.QUALITY;
    }

    @Override
    public String description() {
        return "Control flow nested too deeply";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        int limit = context.properties().getMaxNestingDepth();
        List<Finding> findings = new ArrayList<>();

        for (CallableDeclaration<?> declaration : unit.findAll(CallableDeclaration.class)) {
            Deepest deepest = new Deepest();
            for (Statement statement : declaration.findAll(Statement.class)) {
                if (!isNesting(statement)) {
                    continue;
                }
                int depth = depthOf(statement, declaration);
                if (depth > deepest.depth) {
                    deepest.depth = depth;
                    deepest.node = statement;
                }
            }

            if (deepest.node == null || deepest.depth <= limit) {
                continue;
            }

            findings.add(findingAt(file, deepest.node,
                    deepest.depth > limit + 2 ? Severity.MEDIUM : Severity.LOW,
                    "Flatten the nesting in " + signature(declaration),
                    ("Control flow reaches %d levels deep here, against a limit of %d. Each "
                            + "level is another condition the reader has to keep true in their "
                            + "head to understand the line in front of them.")
                            .formatted(deepest.depth, limit),
                    "Return or continue early for the cases you can dispose of, so the main "
                            + "path stays at the left margin. Guard clauses usually remove two "
                            + "levels at once, and extracting the innermost block into a named "
                            + "method removes the rest.",
                    88, 25));
        }
        return findings;
    }

    /** Mutable holder: the deepest statement found so far in one method. */
    private static final class Deepest {
        private int depth;
        private Node node;
    }

    /**
     * Statements that introduce a level.
     *
     * <p>
     * {@code try} counts because its body is conditional on nothing failing, and
     * a {@code catch} counts separately because its contents are a distinct path.
     */
    private static boolean isNesting(Statement statement) {
        return statement instanceof IfStmt
                || statement instanceof ForStmt
                || statement instanceof ForEachStmt
                || statement instanceof WhileStmt
                || statement instanceof DoStmt
                || statement instanceof SwitchStmt
                || statement instanceof TryStmt;
    }

    /** How many nesting levels sit between a statement and its method. */
    private static int depthOf(Statement statement, CallableDeclaration<?> declaration) {
        int depth = 1;
        Node current = statement;
        Node parent = current.getParentNode().orElse(null);

        while (parent != null && parent != declaration) {
            if (parent instanceof IfStmt enclosing) {
                // An "else if" is a sibling case, not a deeper one: the current node
                // being the else-branch of the enclosing if means this is a chain.
                boolean elseIfChain = enclosing.getElseStmt().isPresent()
                        && enclosing.getElseStmt().get() == current;
                if (!elseIfChain) {
                    depth++;
                }
            } else if (parent instanceof Statement enclosingStatement && isNesting(enclosingStatement)) {
                depth++;
            } else if (parent instanceof CatchClause) {
                depth++;
            }
            current = parent;
            parent = parent.getParentNode().orElse(null);
        }
        return depth;
    }
}