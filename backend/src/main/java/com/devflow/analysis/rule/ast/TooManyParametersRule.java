package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.Parameter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A method taking more parameters than a reader can keep straight.
 *
 * <p>The cost is not typing - it is that call sites become positional puzzles.
 * {@code transfer(from, to, amount, true, false, null)} cannot be read without
 * opening the declaration, and swapping two same-typed arguments compiles fine.
 *
 * <p>Constructors are held to a looser standard, and injected Spring constructors
 * are exempt entirely. A constructor's parameters are its dependencies, and a class
 * with nine collaborators has a design problem that {@code DependencyFanOutRule}
 * describes properly; repeating it here as "too many parameters" would point the
 * author at the wrong fix.
 */
@Component
public class TooManyParametersRule extends AbstractAstRule {

    @Override
    public String id() {
        return "DF-MAINT-010";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.MAINTAINABILITY;
    }

    @Override
    public String description() {
        return "Method takes too many parameters";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        int limit = context.properties().getMaxMethodParameters();
        List<Finding> findings = new ArrayList<>();

        for (CallableDeclaration<?> declaration : unit.findAll(CallableDeclaration.class)) {
            List<Parameter> parameters = declaration.getParameters();
            if (parameters.size() <= limit) {
                continue;
            }
            if (declaration instanceof ConstructorDeclaration) {
                // Dependency injection, not an argument list. DF-MAINT-012 owns it.
                continue;
            }

            String types = parameters.stream()
                    .map(Parameter::getTypeAsString)
                    .collect(Collectors.joining(", "));

            findings.add(findingAt(file, declaration,
                    parameters.size() > limit + 3 ? Severity.MEDIUM : Severity.LOW,
                    "Group the parameters of " + signature(declaration),
                    ("%s takes %d parameters (%s), against a limit of %d. Call sites end up "
                            + "as a row of positional values whose meaning lives in this "
                            + "declaration, and two arguments of the same type can be swapped "
                            + "without the compiler noticing.")
                            .formatted(signature(declaration), parameters.size(), types, limit),
                    "Collect the parameters that always travel together into a small record - "
                            + "a named type makes the call site self-describing and the swap "
                            + "impossible. If some are optional flags, separate methods usually "
                            + "read better than booleans.",
                    // Counted, not guessed; only "is it a problem" is a judgement.
                    90,
                    20));
        }
        return findings;
    }
}
