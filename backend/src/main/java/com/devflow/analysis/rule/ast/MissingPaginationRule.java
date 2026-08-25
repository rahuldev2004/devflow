package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.expr.AnnotationExpr;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * An HTTP endpoint that returns a whole collection with no way to limit it.
 *
 * <p>The response size is decided by the data, not by the caller. That is fine on the
 * day it is written and a problem later, in three places at once: the query loads every
 * row into heap, the serialiser turns all of them into JSON, and the browser renders a
 * list nobody scrolls. All three scale together, so the endpoint degrades from fast to
 * unusable without ever being slow enough to notice in between.
 *
 * <p>Deliberately narrow. Only mapped endpoints, only collection return types, and only
 * when nothing in the signature offers a limit - a {@code Pageable}, a {@code page} or
 * {@code limit} parameter, or a {@code Page}/{@code Slice} return type all count as the
 * author having thought about it. An endpoint returning a fixed small set, like the
 * enabled auth providers, will still be reported; that is the honest cost of not
 * knowing how many rows there are.
 */
@Component
public class MissingPaginationRule extends AbstractAstRule {

    /**
     * Only the read mappings.
     *
     * <p>{@code PostMapping} is absent: a POST returning a collection is answering
     * with what it just did, and asking the caller to paginate that makes no sense.
     */
    private static final Set<String> MAPPINGS = Set.of("GetMapping", "RequestMapping");

    /**
     * Return types whose size is the data's decision rather than the caller's.
     *
     * <p>The {@code <} is required rather than optional. Without it {@code Listener}
     * matches {@code ^List}, and a rule that fires on a return type it has misread is
     * worse than one that misses the rare raw {@code List}.
     */
    private static final Pattern UNBOUNDED_RETURN = Pattern.compile(
            "^(?:List|Set|Collection|Iterable|Stream)<"
                    + "|^ResponseEntity<\\s*(?:List|Set|Collection|Iterable)<"
                    + "|\\[\\]$");

    /** Anything in the signature that lets the caller ask for less than everything. */
    private static final Pattern LIMITING_PARAMETER = Pattern.compile(
            "(?i)^(?:pageable|page|pagerequest|limit|size|pagesize|offset|cursor|after|before|top|first)$");

    @Override
    public String id() {
        return "DF-PERF-013";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.PERFORMANCE;
    }

    @Override
    public String description() {
        return "Endpoint returns an unbounded collection";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();

        for (MethodDeclaration method : unit.findAll(MethodDeclaration.class)) {
            if (!isEndpoint(method) || !returnsCollection(method) || acceptsLimit(method)) {
                continue;
            }

            findings.add(findingAt(file, method, Severity.MEDIUM,
                    "Paginate " + signature(method),
                    ("%s is mapped as an HTTP endpoint and returns %s with no parameter that "
                            + "limits how much comes back. The size of the response is decided "
                            + "by how much data exists: the query loads every row into heap, the "
                            + "serialiser turns all of them into JSON, and the client renders a "
                            + "list nobody scrolls to the end of.")
                            .formatted(signature(method), method.getTypeAsString()),
                    "Take a `Pageable` parameter and return `Page<T>` - Spring Data reads "
                            + "`?page=&size=&sort=` from the query string, applies the limit in "
                            + "SQL, and includes the total count so the client can show a pager. "
                            + "If a page is not wanted here, a hard cap plus a `limit` parameter "
                            + "with a sane default is enough.",
                    // The signature is read exactly; whether this particular
                    // collection can grow is not visible from it.
                    70,
                    25));
        }
        return findings;
    }

    private static boolean isEndpoint(MethodDeclaration method) {
        for (AnnotationExpr annotation : method.getAnnotations()) {
            if (MAPPINGS.contains(annotation.getNameAsString())) {
                return true;
            }
        }
        return false;
    }

    private static boolean returnsCollection(MethodDeclaration method) {
        return UNBOUNDED_RETURN.matcher(method.getTypeAsString()).find();
    }

    private static boolean acceptsLimit(MethodDeclaration method) {
        for (Parameter parameter : method.getParameters()) {
            String type = parameter.getTypeAsString();
            if (type.startsWith("Pageable") || type.startsWith("PageRequest")) {
                return true;
            }
            if (LIMITING_PARAMETER.matcher(parameter.getNameAsString()).find()) {
                return true;
            }
        }
        return false;
    }
}
