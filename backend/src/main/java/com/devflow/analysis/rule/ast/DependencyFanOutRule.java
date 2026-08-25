package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A class with more collaborators than it can plausibly have one job for.
 *
 * <p>Fan-out is counted as the number of distinct types among the instance fields.
 * For a Spring bean those fields <i>are</i> its injected dependencies, so the count
 * is the honest answer to "how much of the system does this class need in order to
 * work" - which is also how many things have to be mocked to test it, and how many
 * unrelated changes can force it to change.
 *
 * <p>Constants are excluded, because {@code static final} fields are not
 * collaborators. So are interfaces and enums, which have no state to fan out from,
 * and value-shaped types, which are data the class holds rather than machinery it
 * calls.
 */
@Component
public class DependencyFanOutRule extends AbstractAstRule {

    /**
     * Types that never count as a dependency.
     *
     * <p>A field of type {@code String} or {@code Duration} is a value the class
     * stores; a field of type {@code PullRequestRepository} is another part of the
     * system it has to talk to. Counting the first kind makes an entity with twelve
     * columns look like a god object, which is the fastest way to get a rule ignored.
     */
    private static final Set<String> VALUE_TYPES = Set.of(
            "boolean", "byte", "short", "char", "int", "long", "float", "double",
            "Boolean", "Byte", "Short", "Character", "Integer", "Long", "Float", "Double",
            "String", "CharSequence", "Number", "BigDecimal", "BigInteger", "UUID",
            "Object", "Instant", "Duration", "LocalDate", "LocalDateTime", "OffsetDateTime",
            "ZonedDateTime", "Date", "Locale", "Pattern", "URI", "URL", "Path",
            "List", "Set", "Map", "Collection", "Queue", "Deque", "Optional",
            "ArrayList", "HashMap", "HashSet", "LinkedHashMap", "LinkedHashSet",
            "EnumMap", "EnumSet", "AtomicInteger", "AtomicLong", "AtomicBoolean",
            "AtomicReference", "Logger", "Log");

    @Override
    public String id() {
        return "DF-MAINT-012";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.MAINTAINABILITY;
    }

    @Override
    public String description() {
        return "Class depends on too many other types";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        int limit = context.properties().getMaxDependencies();
        List<Finding> findings = new ArrayList<>();

        for (ClassOrInterfaceDeclaration declaration : unit.findAll(ClassOrInterfaceDeclaration.class)) {
            if (declaration.isInterface()) {
                // An interface listing many types in its signatures is describing a
                // contract, not accumulating machinery.
                continue;
            }

            Set<String> dependencies = dependenciesOf(declaration);
            if (dependencies.size() <= limit) {
                continue;
            }

            findings.add(findingAt(file, declaration.getName(),
                    dependencies.size() > limit + 4 ? Severity.MEDIUM : Severity.LOW,
                    "Split up " + declaration.getNameAsString(),
                    ("%s holds %d collaborators (%s), against a limit of %d. A class that "
                            + "needs this much of the system to do its work has to change "
                            + "whenever any of it changes, and a test for it starts with %d "
                            + "mocks before it can assert anything.")
                            .formatted(declaration.getNameAsString(), dependencies.size(),
                                    String.join(", ", dependencies), limit, dependencies.size()),
                    "Look for a subset of these that are only used together, by one group of "
                            + "methods - that subset plus those methods is a class waiting to be "
                            + "named. Extracting it usually leaves this one as a thin coordinator "
                            + "with two or three dependencies.",
                    // Field types are read exactly, but the value-type exclusion list
                    // is a judgement about which of them are really collaborators.
                    80,
                    // Extracting a collaborator is real refactoring, not a tidy-up.
                    45));
        }
        return findings;
    }

    private static Set<String> dependenciesOf(ClassOrInterfaceDeclaration declaration) {
        Set<String> dependencies = new LinkedHashSet<>();

        for (FieldDeclaration field : declaration.getFields()) {
            if (field.isStatic()) {
                // Constants and shared singletons, not per-instance wiring.
                continue;
            }
            for (VariableDeclarator variable : field.getVariables()) {
                String type = rawTypeName(variable.getTypeAsString());
                if (!VALUE_TYPES.contains(type)) {
                    dependencies.add(type);
                }
            }
        }
        return dependencies;
    }

    /**
     * {@code Map<String, GitHubClient>} to {@code Map}, {@code Foo[]} to {@code Foo}.
     *
     * <p>The outer type is what the class depends on structurally. Reaching inside
     * the generics would count {@code List<String>} as a dependency on {@code String},
     * which is not a dependency on anything.
     */
    private static String rawTypeName(String type) {
        int generic = type.indexOf('<');
        String raw = generic < 0 ? type : type.substring(0, generic);
        return raw.replace("[]", "").replace("...", "").trim();
    }
}
