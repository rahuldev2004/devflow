package com.devflow.analysis.rule.ast;

import com.devflow.analysis.AnalysisRule;
import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.WhileStmt;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Base class for the rules that read the Java syntax tree.
 *
 * <p>It holds the three things every AST rule needs and none of them should
 * restate: the {@code supports} narrowing to parseable Java, the unwrapping of
 * {@code Optional<CompilationUnit>}, and the translation from a parser node to a
 * {@link Finding} with correct line numbers.
 *
 * <p>Line numbers are the part worth being careful about. JavaParser reports a
 * missing range as {@code Optional.empty()} rather than throwing, so an unguarded
 * rule quietly emits findings on line 0 - which points the reader at the top of the
 * file and reads as a bug in the analyser rather than a defect in their code.
 * {@link #findingAt} falls back to the enclosing declaration, then to line 1.
 *
 * <p>Ancestors are walked with {@link Node#getParentNode()} rather than JavaParser's
 * {@code findAncestor}, which is overloaded with a varargs form that makes the
 * single-argument call ambiguous across versions. The loop is four lines and cannot
 * break under a dependency bump.
 */
public abstract class AbstractAstRule implements AnalysisRule {

    /**
     * Only files the parser could turn into a tree.
     *
     * <p>{@link SourceFile#parseable()} is necessary but not sufficient - the parse
     * itself can still fail - so {@link #apply} also copes with an empty tree.
     */
    @Override
    public boolean supports(SourceFile file) {
        return file.parseable();
    }

    @Override
    public final List<Finding> apply(SourceFile file, RuleContext context) {
        Optional<CompilationUnit> unit = context.ast(file);
        if (unit.isEmpty()) {
            return List.of();
        }
        return analyse(unit.get(), file, context);
    }

    /**
     * The rule's actual work, with a tree in hand.
     *
     * <p>{@code apply} is final so that no subclass can forget the empty-tree case.
     */
    protected abstract List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context);

    // --- Positions -----------------------------------------------------------

    /** First line of a node, or 0 when the parser recorded no range. */
    protected static int startLine(Node node) {
        return node.getBegin().map(position -> position.line).orElse(0);
    }

    /** Last line of a node, or 0 when the parser recorded no range. */
    protected static int endLine(Node node) {
        return node.getEnd().map(position -> position.line).orElse(0);
    }

    /**
     * Lines a node spans, counting both ends.
     *
     * <p>Returns 0 for an unknown range, which callers must read as "cannot judge"
     * rather than "small" - the difference decides whether a threshold rule stays
     * silent or reports every method in a file the parser struggled with.
     */
    protected static int lineSpan(Node node) {
        int begin = startLine(node);
        int end = endLine(node);
        return begin == 0 || end == 0 ? 0 : end - begin + 1;
    }

    // --- Loops ---------------------------------------------------------------

    /**
     * Whether a node is one of Java's four loop forms.
     *
     * <p>Shared rather than repeated in each performance rule: three of them ask this
     * question, and a version that forgot {@code do/while} in one place but not the
     * others would be a difference nobody could explain.
     */
    protected static boolean isLoop(Node node) {
        return node instanceof ForStmt
                || node instanceof ForEachStmt
                || node instanceof WhileStmt
                || node instanceof DoStmt;
    }

    /**
     * Every loop in a subtree, outermost first.
     *
     * <p>Order comes from {@link Node#findAll}, which walks the tree in source order,
     * so an outer loop is always seen before the loops it contains. The nesting rule
     * depends on that.
     */
    protected static List<Statement> loopsIn(Node node) {
        List<Statement> loops = new ArrayList<>();
        for (Statement statement : node.findAll(Statement.class)) {
            if (isLoop(statement)) {
                loops.add(statement);
            }
        }
        return loops;
    }

    // --- Ancestors -----------------------------------------------------------

    /** Nearest enclosing node of the given type, if any. */
    protected static <T extends Node> Optional<T> ancestorOf(Node node, Class<T> type) {
        Optional<Node> parent = node.getParentNode();
        while (parent.isPresent()) {
            Node candidate = parent.get();
            if (type.isInstance(candidate)) {
                return Optional.of(type.cast(candidate));
            }
            parent = candidate.getParentNode();
        }
        return Optional.empty();
    }

    /** The method or constructor a node sits in, if any. */
    protected static Optional<CallableDeclaration<?>> enclosingCallable(Node node) {
        Optional<Node> parent = node.getParentNode();
        while (parent.isPresent()) {
            Node candidate = parent.get();
            if (candidate instanceof CallableDeclaration<?> callable) {
                return Optional.of(callable);
            }
            parent = candidate.getParentNode();
        }
        return Optional.empty();
    }

    /**
     * A readable name for whatever declaration encloses this node.
     *
     * <p>Findings read better for it: "the loop in syncPullRequests()" tells the
     * reader where to look in a way "line 214" does not, particularly in a review UI
     * that shows a snippet rather than the whole file.
     */
    protected static String enclosingName(Node node) {
        return enclosingCallable(node).map(AbstractAstRule::signature).orElse("this file");
    }

    /** Label for a method or constructor, for messages that name it. */
    protected static String signature(CallableDeclaration<?> declaration) {
        String name = declaration.getNameAsString();
        if (declaration instanceof ConstructorDeclaration) {
            return name + " constructor";
        }
        return declaration instanceof MethodDeclaration ? name + "()" : name;
    }

    // --- Findings ------------------------------------------------------------

    /**
     * A finding anchored to a node, with snippet and line range filled in.
     *
     * <p>The end line is capped a dozen lines past the start. A finding that
     * highlights a 200-line method highlights nothing, and the snippet is meant to
     * show the reader the problem, not the whole context.
     */
    protected Finding findingAt(SourceFile file, Node node, Severity severity, String title,
                               String message, String suggestion, int confidence, int effortMinutes) {
        int begin = startLine(node);
        if (begin == 0) {
            begin = enclosingCallable(node)
                    .map(AbstractAstRule::startLine)
                    .filter(line -> line > 0)
                    .orElse(1);
        }
        int end = endLine(node);
        end = Math.min(end == 0 ? begin : end, begin + 12);

        return Finding.builder()
                .ruleId(id())
                .category(category())
                .severity(severity)
                .title(title)
                .message(message)
                .suggestion(suggestion)
                .filePath(file.path())
                .startLine(begin)
                .endLine(end)
                .codeSnippet(file.snippet(begin, end))
                .confidence(confidence)
                .estimatedEffortMinutes(effortMinutes)
                .build();
    }
}
