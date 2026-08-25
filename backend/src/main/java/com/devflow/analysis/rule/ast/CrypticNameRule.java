package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.ForStmt;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * One- and two-character names for things that are neither counters nor coordinates.
 *
 * <p>{@code String s} and {@code Repository r} cost the reader a lookup on every line
 * that mentions them, and the lookup gets longer as the method does. The fix is
 * almost free, which is why this is worth reporting despite being small.
 *
 * <p>The exemptions are the entire craft of this rule, because short names are
 * idiomatic in several places and flagging them would make the rule noise:
 *
 * <ul>
 *   <li><b>Loop counters.</b> {@code for (int i = 0; ...)} is the clearest way to
 *       write that, and {@code index} is not an improvement.
 *   <li><b>Lambda parameters.</b> {@code .map(p -> p.line)} lives and dies on one
 *       line; the type is right there in the call.
 *   <li><b>Caught exceptions.</b> {@code e} is universal.
 *   <li><b>Names that are words.</b> {@code id}, {@code ok}, {@code db}, {@code to}
 *       and the coordinate letters mean something on their own.
 * </ul>
 *
 * <p>Reported one finding per method, listing the names, for the same reason as
 * {@code MagicNumberRule}: a method with five terse names has one habit, not five
 * defects.
 */
@Component
public class CrypticNameRule extends AbstractAstRule {

    /**
     * Short names that are already words, or are fixed convention.
     *
     * <p>{@code e}, {@code ex} and {@code it} are deliberately absent. Their real
     * uses - a caught exception, a lambda parameter - are exempted structurally by
     * {@link #exempt(Parameter)}, so listing them here would only excuse the case
     * that is actually worth renaming: a local variable in the middle of a method.
     */
    private static final Set<String> ACCEPTED = Set.of(
            "i", "j", "k", "n", "x", "y", "z", "w", "id", "ok", "db", "io", "os", "to",
            "up", "dx", "dy", "dz", "in", "at", "on", "of", "by", "no", "kv",
            "ms", "ns", "px", "sb", "el", "fn", "cb", "pk", "fk");

    private static final int SHORT = 2;

    @Override
    public String id() {
        return "DF-QUAL-014";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.QUALITY;
    }

    @Override
    public String description() {
        return "Single-letter or two-letter names outside loop counters";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();

        for (CallableDeclaration<?> declaration : unit.findAll(CallableDeclaration.class)) {
            Set<String> cryptic = new LinkedHashSet<>();
            Node first = null;

            for (Parameter parameter : declaration.findAll(Parameter.class)) {
                if (exempt(parameter) || !isCryptic(parameter.getNameAsString())) {
                    continue;
                }
                if (cryptic.add(parameter.getNameAsString()) && first == null) {
                    first = parameter;
                }
            }

            for (VariableDeclarator variable : declaration.findAll(VariableDeclarator.class)) {
                if (exempt(variable) || !isCryptic(variable.getNameAsString())) {
                    continue;
                }
                if (cryptic.add(variable.getNameAsString()) && first == null) {
                    first = variable;
                }
            }

            if (first == null) {
                continue;
            }

            findings.add(findingAt(file, first, Severity.LOW,
                    "Give the short names in " + signature(declaration) + " real ones",
                    ("%s declares %s with %s. A name this short tells the reader nothing, so "
                            + "every line that uses it sends them back to the declaration to "
                            + "remember what it holds - and that walk gets longer as the method "
                            + "grows.")
                            .formatted(signature(declaration),
                                    cryptic.size() == 1 ? "a name" : cryptic.size() + " names",
                                    String.join(", ", cryptic)),
                    "Rename each to what it holds rather than what type it is - `pullRequest`, "
                            + "not `pr` or `p`. Loop counters, lambda parameters and caught "
                            + "exceptions are already excluded, so anything reported here is a "
                            + "value the reader has to carry through the method.",
                    // Length is exact; whether a given short name is unclear in its
                    // own context is not, and the exemption list cannot be complete.
                    70,
                    // A rename per name, with the compiler doing the work.
                    Math.max(3, cryptic.size() * 2)));
        }
        return findings;
    }

    private static boolean isCryptic(String name) {
        return name.length() <= SHORT && !ACCEPTED.contains(name);
    }

    /**
     * Lambda parameters and caught exceptions, which are conventionally short.
     *
     * <p>Checked on the immediate parent, since JavaParser models both as ordinary
     * {@link Parameter} nodes and there is no other way to tell them from a method's
     * own parameters.
     */
    private static boolean exempt(Parameter parameter) {
        Node parent = parameter.getParentNode().orElse(null);
        return parent instanceof LambdaExpr || parent instanceof CatchClause;
    }

    /** Variables declared in a {@code for} header - the classic {@code i}, {@code j}. */
    private static boolean exempt(VariableDeclarator variable) {
        Node parent = variable.getParentNode().orElse(null);
        if (!(parent instanceof VariableDeclarationExpr declaration)) {
            // A field, or a pattern this rule does not model. Fields are the class's
            // vocabulary and are named in one place; DF-QUAL-014 is about the names a
            // reader has to carry through a method body.
            return true;
        }
        return declaration.getParentNode().orElse(null) instanceof ForStmt;
    }
}
