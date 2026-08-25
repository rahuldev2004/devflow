package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.stmt.Statement;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A loop inside a loop - quadratic work, or worse.
 *
 * <p>Reported at the innermost loop of a nest, once, because that is where the
 * multiplied work happens and where the fix goes. Two levels over the same small
 * collection is nothing; two levels over two collections that both grow with the
 * customer base is a page that gets slower every month, and the code looks the same
 * either way.
 *
 * <p>Confidence is deliberately middling. Walking a grid, a matrix or a fixed set of
 * dimensions is genuinely nested and genuinely fine, and a syntax tree cannot tell
 * that from a lookup that should have been a map. The message therefore describes the
 * condition under which it matters rather than asserting a defect.
 */
@Component
public class NestedLoopRule extends AbstractAstRule {

    @Override
    public String id() {
        return "DF-PERF-012";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.PERFORMANCE;
    }

    @Override
    public String description() {
        return "Nested loops over collections";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();

        for (Statement loop : loopsIn(unit)) {
            if (containsLoop(loop)) {
                // Not the innermost level of this nest. The inner one will be
                // visited on its own and reports for the whole chain.
                continue;
            }
            int depth = loopDepthOf(loop);
            if (depth < 2) {
                continue;
            }

            findings.add(findingAt(file, loop,
                    depth > 2 ? Severity.MEDIUM : Severity.LOW,
                    "Check the cost of these " + depth + " nested loops",
                    ("This loop sits %d levels deep in %s, so its body runs once per "
                            + "combination of the enclosing elements. If both collections grow "
                            + "with your data, the work grows with the product of their sizes - "
                            + "two lists of a thousand items is a million iterations, from code "
                            + "that reads as two simple loops.")
                            .formatted(depth, enclosingName(loop)),
                    "If the inner loop is searching the inner collection for something that "
                            + "matches the outer element, build a Map keyed on the match field "
                            + "once before the outer loop and look up instead of scanning - that "
                            + "turns the product into a sum. Nesting over fixed dimensions, like "
                            + "a grid or a matrix, is fine as it stands.",
                    // The nesting is exact; whether the collections are large enough
                    // for it to matter is not visible from the syntax.
                    65,
                    30));
        }
        return findings;
    }

    /** Whether this loop has another loop inside it. */
    private static boolean containsLoop(Statement loop) {
        for (Statement inner : loopsIn(loop)) {
            if (inner != loop) {
                return true;
            }
        }
        return false;
    }

    /**
     * How many loops enclose this one, counting itself.
     *
     * <p>Stops at the enclosing method rather than the file, so two sibling methods
     * each containing one loop are not read as a nest.
     */
    private static int loopDepthOf(Statement loop) {
        int depth = 1;
        Node current = loop.getParentNode().orElse(null);

        while (current != null && !(current instanceof CallableDeclaration<?>)) {
            if (isLoop(current)) {
                depth++;
            }
            current = current.getParentNode().orElse(null);
        }
        return depth;
    }
}
