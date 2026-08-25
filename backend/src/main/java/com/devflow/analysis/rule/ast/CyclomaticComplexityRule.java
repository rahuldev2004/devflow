package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.WhileStmt;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Cyclomatic complexity: how many independent paths run through a method.
 *
 * <p>Counted the standard way - one, plus one for every branch point. The number is
 * useful because it is also the number of test cases needed to cover the method, so
 * "complexity 19" and "you would need 19 tests" are the same statement.
 *
 * <p>Two details that decide whether the number means anything:
 *
 * <ul>
 *   <li>{@code &&} and {@code ||} count. {@code if (a && b)} has two paths through
 *       it, not one, and short-circuiting is exactly why - {@code b} may never be
 *       evaluated. A counter that ignores them under-reports the methods that hide
 *       their branching inside conditions.
 *   <li>A {@code switch} counts one per non-default label, not one for the switch.
 *       {@code default} is the fall-through that already exists.
 * </ul>
 *
 * <p>This is deliberately separate from {@code DeepNestingRule}: a flat method with
 * fifteen sequential {@code if}s is complex but not nested, and a method three levels
 * deep inside a single loop is nested but simple. They fail differently and are fixed
 * differently.
 */
@Component
public class CyclomaticComplexityRule extends AbstractAstRule {

    @Override
    public String id() {
        return "DF-MAINT-011";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.MAINTAINABILITY;
    }

    @Override
    public String description() {
        return "Method has too many independent paths";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        int limit = context.properties().getMaxCyclomaticComplexity();
        List<Finding> findings = new ArrayList<>();

        for (CallableDeclaration<?> declaration : unit.findAll(CallableDeclaration.class)) {
            int complexity = complexityOf(declaration);
            if (complexity <= limit) {
                continue;
            }

            findings.add(findingAt(file, declaration,
                    complexity > limit * 2 ? Severity.MEDIUM : Severity.LOW,
                    "Reduce the branching in " + signature(declaration),
                    ("%s has a cyclomatic complexity of %d, against a limit of %d. That is "
                            + "also the number of distinct paths through it, so covering this "
                            + "method properly would take around %d test cases - which is why "
                            + "methods like this tend to be the ones without tests.")
                            .formatted(signature(declaration), complexity, limit, complexity),
                    "Pull each cluster of related conditions into a named boolean method or a "
                            + "small predicate, so the top level reads as a list of decisions "
                            + "rather than the decisions themselves. Replacing a long if/else "
                            + "chain over a type or status with a switch, a map lookup or "
                            + "polymorphism removes most of the count at once.",
                    // The count is exact; whether this particular method is too
                    // complex to work with is not.
                    85,
                    // Untangling branches is slower than splitting by length, and
                    // scales with how far past the limit the method has drifted.
                    Math.max(20, (complexity - limit) * 5)));
        }
        return findings;
    }

    /** One, plus one per branch point inside the declaration. */
    private static int complexityOf(CallableDeclaration<?> declaration) {
        int complexity = 1;

        complexity += declaration.findAll(IfStmt.class).size();
        complexity += declaration.findAll(ForStmt.class).size();
        complexity += declaration.findAll(ForEachStmt.class).size();
        complexity += declaration.findAll(WhileStmt.class).size();
        complexity += declaration.findAll(DoStmt.class).size();
        complexity += declaration.findAll(CatchClause.class).size();
        complexity += declaration.findAll(ConditionalExpr.class).size();

        for (SwitchEntry entry : declaration.findAll(SwitchEntry.class)) {
            // No labels means `default`, which is not an extra path - it is the
            // path that exists whether you write it or not.
            complexity += entry.getLabels().size();
        }

        for (BinaryExpr expression : declaration.findAll(BinaryExpr.class)) {
            if (expression.getOperator() == BinaryExpr.Operator.AND
                    || expression.getOperator() == BinaryExpr.Operator.OR) {
                complexity++;
            }
        }

        // Nested lambdas and anonymous classes are counted with their host method.
        // Splitting them out would let a method hide arbitrary branching inside a
        // stream pipeline and score as trivial - which is the shape this rule most
        // needs to catch in modern code.
        return complexity;
    }
}
