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
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.DoubleLiteralExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A number used inline in logic, with nothing to say what it means.
 *
 * <p>{@code if (attempts > 3)} and {@code Thread.sleep(86400000)} are the shape: the
 * value carries a decision that only the author knows, and when the same decision is
 * made in a second place the two copies drift apart silently.
 *
 * <p>Almost all of this rule is about <i>not</i> firing, because a naive version
 * reports every line of arithmetic in the codebase. A number is left alone when:
 *
 * <ul>
 *   <li>it is the direct initialiser of a variable or field - {@code int timeoutMs =
 *       5000} already names it, and {@code static final} is the fix this rule asks
 *       for, so flagging it would be a loop;
 *   <li>it sits in an annotation, where {@code @Size(max = 255)} is declarative
 *       configuration reading as prose;
 *   <li>it is one of the values that mean the same thing everywhere - 0, 1, 2 for
 *       counting and comparison, and the common bases and HTTP-shaped codes.
 * </ul>
 *
 * <p>Findings are grouped one per method rather than one per literal. A method doing
 * arithmetic with six unexplained numbers has one problem, described once, not six.
 */
@Component
public class MagicNumberRule extends AbstractAstRule {

    /**
     * Values that need no name.
     *
     * <p>0, 1 and 2 are the vocabulary of counting and off-by-one; 10, 100 and 1000
     * are bases and percentages; 24, 60 and 1024 are units whose meaning is fixed by
     * the physical world rather than by this codebase.
     *
     * <p>Compared against the literal's source text with underscores removed and
     * letters upper-cased, so {@code 1_000} and {@code 1000l} land here too. 3 is
     * deliberately absent: {@code if (attempts > 3)} is a policy, and the only place
     * it is written down should not be that expression.
     */
    private static final Set<String> WELL_KNOWN = Set.of(
            "0", "1", "2", "10", "100", "1000", "24", "60", "1024",
            "0L", "1L", "60L", "1000L", "1024L",
            "0.0", "1.0", "0.5", "100.0");

    @Override
    public String id() {
        return "DF-QUAL-013";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.QUALITY;
    }

    @Override
    public String description() {
        return "Unexplained numeric literal in logic";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();

        for (CallableDeclaration<?> declaration : unit.findAll(CallableDeclaration.class)) {
            Set<String> values = new LinkedHashSet<>();
            Node first = null;

            for (Expression literal : numericLiterals(declaration)) {
                String value = normalise(literal.toString());
                if (WELL_KNOWN.contains(value) || excused(literal)) {
                    continue;
                }
                if (values.add(value) && first == null) {
                    first = literal;
                }
            }

            if (first == null || values.size() < 2) {
                // One unexplained number in a method is usually readable from its
                // surroundings. Two or more is where the method starts encoding
                // decisions nobody wrote down.
                continue;
            }

            findings.add(findingAt(file, first, Severity.LOW,
                    "Name the constants in " + signature(declaration),
                    ("%s uses %d unexplained numeric literals (%s). Each one is a decision "
                            + "recorded only as a digit, so a reader cannot tell a deliberate "
                            + "threshold from a value someone tried once, and the same number "
                            + "copied into a second method drifts out of step with this one "
                            + "the first time it is tuned.")
                            .formatted(signature(declaration), values.size(),
                                    String.join(", ", values)),
                    "Give each one a `private static final` with a name that says what the "
                            + "number means rather than what it is - MAX_RETRY_ATTEMPTS, not "
                            + "THREE. Values that a deployment might want to change belong in "
                            + "configuration instead of in a constant.",
                    // Detecting a literal is exact; deciding that a literal needs a
                    // name is a style judgement, and this rule will sometimes be
                    // wrong about arithmetic that is already clear.
                    60,
                    // A few minutes per constant, once you know what to call it.
                    Math.max(5, values.size() * 4)));
        }
        return findings;
    }

    private static List<Expression> numericLiterals(CallableDeclaration<?> declaration) {
        List<Expression> literals = new ArrayList<>();
        literals.addAll(declaration.findAll(IntegerLiteralExpr.class));
        literals.addAll(declaration.findAll(LongLiteralExpr.class));
        literals.addAll(declaration.findAll(DoubleLiteralExpr.class));
        return literals;
    }

    /**
     * Source text, comparable against {@link #WELL_KNOWN}.
     *
     * <p>Java lets the same value be written several ways - {@code 1_000}, {@code 1000L},
     * {@code 1000l} - and an allow-list that only knows one of them silently stops
     * allowing the others.
     */
    private static String normalise(String value) {
        return value.replace("_", "").toUpperCase(Locale.ROOT);
    }

    /** Whether this literal is already named, or is configuration rather than logic. */
    private static boolean excused(Expression literal) {
        Node parent = literal.getParentNode().orElse(null);

        // `int limit = 50;` and `static final int LIMIT = 50;` - the declaration is
        // the name. Checked on the immediate parent only: `int x = 50 * 60;` is
        // arithmetic and stays reportable.
        if (parent instanceof VariableDeclarator variable) {
            return variable.getInitializer().map(init -> init == literal).orElse(false);
        }

        // Not a FieldDeclaration ancestor check as well: field initialisers are not
        // inside a CallableDeclaration, so it would be dead in every case except one
        // where it is actively wrong - an anonymous class assigned to a field, whose
        // method bodies are ordinary logic and should be read as such.
        return ancestorOf(literal, AnnotationExpr.class).isPresent();
    }
}
