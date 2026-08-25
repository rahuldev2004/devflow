package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.stmt.Statement;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Building a string by concatenation inside a loop.
 *
 * <p>Java strings are immutable, so {@code result += line} allocates a new string and
 * copies everything written so far. Doing that once per iteration makes the loop
 * quadratic in the length of the output: a thousand lines is half a million character
 * copies, and the growth is in the copying, not the loop, so it does not show up
 * anywhere obvious in a profile of the loop body.
 *
 * <p>Type resolution would settle this exactly; without it, the rule collects the
 * names declared as {@code String} in the same method and only reports assignments to
 * those. That misses a field being appended to and a string held in a {@code var},
 * which is the right way to be wrong here - a false report on {@code total += price}
 * teaches the reader to distrust the analyser.
 */
@Component
public class StringConcatInLoopRule extends AbstractAstRule {

    @Override
    public String id() {
        return "DF-PERF-011";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.PERFORMANCE;
    }

    @Override
    public String description() {
        return "String built by concatenation inside a loop";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();

        for (CallableDeclaration<?> declaration : unit.findAll(CallableDeclaration.class)) {
            Set<String> strings = stringNamesIn(declaration);
            if (strings.isEmpty()) {
                continue;
            }

            for (Statement loop : loopsIn(declaration)) {
                AssignExpr growth = firstConcatIn(loop, strings);
                if (growth == null) {
                    continue;
                }

                String name = growth.getTarget().toString();
                findings.add(findingAt(file, growth, Severity.MEDIUM,
                        "Build `" + name + "` with a StringBuilder",
                        ("`%s` is a String and is appended to on every iteration of this loop, "
                                + "in %s. Strings are immutable, so each append allocates a new "
                                + "one and copies everything accumulated so far - the work grows "
                                + "with the square of the output length, and the copying happens "
                                + "outside the loop body where a profiler will not point at it.")
                                .formatted(name, signature(declaration)),
                        "Declare a StringBuilder before the loop, call `append` inside it, and "
                                + "`toString()` once afterwards. If the loop is joining values "
                                + "with a separator, `String.join` or "
                                + "`Collectors.joining(\", \")` says the same thing in one line "
                                + "and gets the trailing separator right for free.",
                        // The name is known to be a String and the loop is certain;
                        // what is unproven is that the loop runs enough times to
                        // matter, which is why this is not HIGH.
                        85,
                        10));
            }
        }
        return findings;
    }

    /**
     * Local variables declared as {@code String} in this method.
     *
     * <p>{@code var} is excluded on purpose. The declared type is the only evidence
     * available, and treating an inferred type as a String would put the rule back to
     * guessing.
     */
    private static Set<String> stringNamesIn(CallableDeclaration<?> declaration) {
        Set<String> names = new HashSet<>();
        for (VariableDeclarator variable : declaration.findAll(VariableDeclarator.class)) {
            if ("String".equals(variable.getTypeAsString())) {
                names.add(variable.getNameAsString());
            }
        }
        return names;
    }

    /** The first append to a known String inside this loop, or null. */
    private static AssignExpr firstConcatIn(Statement loop, Set<String> strings) {
        for (AssignExpr assignment : loop.findAll(AssignExpr.class)) {
            if (!(assignment.getTarget() instanceof NameExpr target)) {
                continue;
            }
            if (!strings.contains(target.getNameAsString())) {
                continue;
            }
            if (isAppend(assignment, target.getNameAsString())) {
                return assignment;
            }
        }
        return null;
    }

    /**
     * Whether an assignment grows the string rather than replacing it.
     *
     * <p>Two forms mean the same thing: {@code s += x}, and the long-hand
     * {@code s = s + x}. A plain {@code s = x} inside a loop is a reassignment, not
     * accumulation, and costs nothing.
     */
    private static boolean isAppend(AssignExpr assignment, String name) {
        if (assignment.getOperator() == AssignExpr.Operator.PLUS) {
            return true;
        }
        if (assignment.getOperator() != AssignExpr.Operator.ASSIGN) {
            return false;
        }
        return assignment.getValue() instanceof BinaryExpr sum
                && sum.getOperator() == BinaryExpr.Operator.PLUS
                && mentions(sum, name);
    }

    /** Whether the variable being assigned also appears on the right-hand side. */
    private static boolean mentions(Expression expression, String name) {
        for (NameExpr mention : expression.findAll(NameExpr.class)) {
            if (mention.getNameAsString().equals(name)) {
                return true;
            }
        }
        return false;
    }
}
