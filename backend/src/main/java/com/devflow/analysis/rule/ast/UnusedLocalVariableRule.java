package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.TryStmt;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A local variable that is declared and then never read.
 *
 * <p>Worth reporting for two different reasons. The harmless case is clutter - a
 * leftover from a refactor that the reader still has to understand before ignoring.
 * The dangerous case is a mistake: a computed result that was meant to be returned or
 * asserted on, or a value assigned to the wrong variable, where the dead local is the
 * only visible trace of the bug.
 *
 * <p>Uses are counted by name within the enclosing method, and the counting is
 * deliberately generous - an assignment to the variable counts as a use even though
 * it is a write rather than a read. That under-reports, which is the right direction:
 * a false "unused" claim about a variable the author can see being used is the kind of
 * finding that gets an analyser switched off.
 *
 * <p>Two structural exclusions. A {@code try}-with-resources variable is used by the
 * {@code try} itself, invisibly, and a method that declares the same name twice in
 * different scopes cannot be judged by name alone, so both are left alone.
 */
@Component
public class UnusedLocalVariableRule extends AbstractAstRule {

    @Override
    public String id() {
        return "DF-QUAL-015";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.QUALITY;
    }

    @Override
    public String description() {
        return "Local variable is never read";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();

        for (CallableDeclaration<?> declaration : unit.findAll(CallableDeclaration.class)) {
            Map<String, Integer> mentions = new HashMap<>();
            for (NameExpr mention : declaration.findAll(NameExpr.class)) {
                mentions.merge(mention.getNameAsString(), 1, Integer::sum);
            }

            for (VariableDeclarator variable : locals(declaration)) {
                String name = variable.getNameAsString();
                if (mentions.getOrDefault(name, 0) > 0 || deliberate(name)) {
                    continue;
                }

                findings.add(findingAt(file, variable, Severity.LOW,
                        "Remove or use `" + name + "`",
                        ("`%s` is declared in %s and never read afterwards. Sometimes that is "
                                + "just a leftover from an earlier version of the method. "
                                + "Sometimes it is the visible half of a bug - a value that was "
                                + "meant to be returned, asserted on, or passed along, and "
                                + "quietly is not.")
                                .formatted(name, signature(declaration)),
                        "Check what the initialiser was for before deleting it. If the call on "
                                + "the right-hand side has a side effect you still want, keep the "
                                + "call and drop the assignment; if the value was supposed to go "
                                + "somewhere, this is where it stopped.",
                        // Name-based counting cannot see shadowing in a nested scope,
                        // and reflection or a debugger can read a "dead" local.
                        80,
                        2));
            }
        }
        return findings;
    }

    /**
     * Locals worth judging: declared in a statement, with a name unique in the method.
     *
     * <p>The uniqueness filter is what makes the name-based use count safe. Two
     * {@code for} loops each declaring {@code result} would make either one look used
     * because of the other, and - worse - a shadowed name in an inner block would make
     * the outer one look used when it is not.
     */
    private static List<VariableDeclarator> locals(CallableDeclaration<?> declaration) {
        List<VariableDeclarator> candidates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<String> duplicated = new HashSet<>();

        for (VariableDeclarator variable : declaration.findAll(VariableDeclarator.class)) {
            Node parent = variable.getParentNode().orElse(null);
            if (!(parent instanceof VariableDeclarationExpr expression)) {
                // A field of an anonymous class declared inside this method. Field
                // visibility is not local visibility, so this rule cannot judge it.
                continue;
            }
            if (isTryResource(expression)) {
                continue;
            }
            if (!seen.add(variable.getNameAsString())) {
                duplicated.add(variable.getNameAsString());
            }
            candidates.add(variable);
        }

        candidates.removeIf(variable -> duplicated.contains(variable.getNameAsString()));
        return candidates;
    }

    /** {@code try (var stream = ...)} - consumed by the {@code try}, not by a mention. */
    private static boolean isTryResource(VariableDeclarationExpr expression) {
        return expression.getParentNode().orElse(null) instanceof TryStmt;
    }

    /** The conventional ways of saying "I know, and I meant it". */
    private static boolean deliberate(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.startsWith("_") || lower.startsWith("ignored") || lower.startsWith("unused");
    }
}
