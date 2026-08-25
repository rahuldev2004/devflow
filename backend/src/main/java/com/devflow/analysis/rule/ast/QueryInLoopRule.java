package com.devflow.analysis.rule.ast;

import com.devflow.analysis.Finding;
import com.devflow.analysis.RuleContext;
import com.devflow.analysis.SourceFile;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.stmt.Statement;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A query or remote call inside a loop - the N+1 problem (blueprint section 8).
 *
 * <p>This is the most expensive defect the analyser looks for, and the least visible
 * in review. The code reads perfectly: fetch the pull requests, then for each one
 * fetch its author. It passes every test, because a test fixture has three rows. In
 * production the same six lines issue one call per row, and a page that took 40ms
 * against seed data takes eleven seconds against a real table - with the cost sitting
 * in round-trip latency, where no amount of database tuning reaches it.
 *
 * <p>HTTP clients are included alongside repositories. The failure mode is identical -
 * per-element latency that scales with the collection - and calling GitHub once per
 * pull request is exactly how this codebase would hit it.
 *
 * <p>Detection needs two signals to agree, because either alone is far too broad. The
 * call has to <i>look</i> like data access - by the receiver it is called on, or by a
 * name from the Spring Data vocabulary - and it has to be inside a loop. One finding
 * per loop, naming the call, since fixing the loop fixes every call in it.
 */
@Component
public class QueryInLoopRule extends AbstractAstRule {

    /**
     * Receivers that mean "this leaves the process".
     *
     * <p>Matched against the expression the method is called on, so it catches
     * {@code userRepository.findById(...)} and {@code this.jdbcTemplate.query(...)}
     * alike. Naming conventions are all that is available here - the analyser has no
     * type resolution, only a syntax tree - but repository, DAO and client naming is
     * close to universal, and the loop half of the check carries the rest of the
     * confidence.
     *
     * <p>{@code service} is deliberately not in this list. A service method called per
     * element is ordinary code, and including it would make the rule fire on most
     * loops in most Spring codebases.
     */
    private static final Pattern REMOTE_RECEIVER = Pattern.compile(
            "(?i)(repository|repositories|\\brepo\\b|\\bdao\\b|entitymanager|\\bem\\b"
                    + "|jdbctemplate|jdbcclient|namedparameterjdbctemplate|\\bsession\\b"
                    + "|sessionfactory|mongotemplate|\\bmapper\\b|datasource"
                    + "|resttemplate|webclient|httpclient|\\bfeign|graphql)");

    /**
     * Spring Data and JPA method names, for calls whose receiver gives nothing away.
     *
     * <p>{@code findAll} on a variable called {@code x} is still a query. The shape is
     * "a known verb, then either nothing or a capitalised suffix", which is what
     * distinguishes {@code findByAuthor} from {@code finder}.
     */
    private static final Pattern REMOTE_METHOD = Pattern.compile(
            "^(?:find|read|query|count|exists|delete|remove|save|persist|merge|update|insert"
                    + "|createQuery|createNativeQuery|executeQuery|executeUpdate|getOne|getById"
                    + "|getReferenceById|fetch)(?:[A-Z_].*)?$");

    /**
     * Calls that satisfy the name pattern but never leave the process.
     *
     * <p>{@code findAny} and {@code findFirst} are the Stream API; {@code readLine} and
     * {@code readValue} are IO and JSON. Without this, every stream pipeline in a loop
     * reports as an N+1 and the rule becomes noise.
     */
    private static final Pattern LOCAL_LOOKALIKE = Pattern.compile(
            "^(?:findAny|findFirst|findAndRegisterModules|readLine|readString|readAllBytes"
                    + "|readValue|readTree|readObject|countTokens|removeIf|removeAll"
                    + "|deleteCharAt|deleteOnExit|updateAndGet|saveAs|queueMicrotask)$");

    @Override
    public String id() {
        return "DF-PERF-010";
    }

    @Override
    public FindingCategory category() {
        return FindingCategory.PERFORMANCE;
    }

    @Override
    public String description() {
        return "Database or remote call inside a loop (N+1)";
    }

    @Override
    protected List<Finding> analyse(CompilationUnit unit, SourceFile file, RuleContext context) {
        List<Finding> findings = new ArrayList<>();

        // Nested loops both contain the inner call, so it is found twice and anchored
        // at the same node both times. Identical fingerprints, which the engine
        // de-duplicates - checking for enclosing loops here would cost more code to
        // reach the same place.
        for (Statement loop : loopsIn(unit)) {
            MethodCallExpr call = firstRemoteCallIn(loop);
            if (call == null) {
                continue;
            }

            String label = call.getNameAsString() + "()";
            findings.add(findingAt(file, call, Severity.HIGH,
                    "Fetch outside the loop instead of calling " + label + " inside it",
                    ("%s is called on every iteration of this loop, in %s. That is one round "
                            + "trip per element: the cost is not the call but the latency, "
                            + "repeated, so it scales with the collection and stays invisible "
                            + "until the collection is real. Test fixtures with a handful of "
                            + "rows will never show it.")
                            .formatted(label, enclosingName(call)),
                    "Replace the per-element call with one call before the loop that fetches "
                            + "everything the loop needs - `findAllById(ids)`, a query with an "
                            + "`IN` clause, or a single batch endpoint - then look results up "
                            + "from a map inside the loop. If the loop walks a lazily-loaded "
                            + "association, a JPQL `join fetch` or an `@EntityGraph` on the "
                            + "original query fixes it at the source.",
                    // Two independent signals agreeing, without type resolution to
                    // confirm the receiver really is a repository.
                    75,
                    // Restructuring a fetch, plus checking nothing depended on the
                    // per-element ordering.
                    40));
        }
        return findings;
    }

    /**
     * The first data-access call inside a loop, or null.
     *
     * <p>First rather than all: a loop body making four repository calls has one
     * defect - the loop - and four findings on the same three lines would bury it.
     */
    private static MethodCallExpr firstRemoteCallIn(Statement loop) {
        for (MethodCallExpr call : loop.findAll(MethodCallExpr.class)) {
            if (isRemote(call)) {
                return call;
            }
        }
        return null;
    }

    private static boolean isRemote(MethodCallExpr call) {
        String name = call.getNameAsString();
        if (LOCAL_LOOKALIKE.matcher(name).find()) {
            return false;
        }
        if (REMOTE_METHOD.matcher(name).find()) {
            return true;
        }
        return call.getScope()
                .map(Expression::toString)
                .map(receiver -> REMOTE_RECEIVER.matcher(receiver).find())
                .orElse(false);
    }
}
