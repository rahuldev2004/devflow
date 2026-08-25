package com.devflow.ai;

import java.util.Map;

/**
 * What the reviewer knows about the quality, performance and maintainability rules.
 *
 * <p>The tone is different from {@link SecurityInsights} on purpose. These findings are
 * judgements, and the confidence numbers say so: whether a literal deserves a name
 * genuinely depends on the code around it, so the advice for that rule is scored 60 and
 * not 90. A reviewer who overstates the small things is not believed about the large
 * ones.
 *
 * <p>Each entry answers the question a rule cannot: not "what matched here" but "what
 * goes wrong if this stays". Several of these issues are harmless today and expensive
 * later, and the explanation is the only place that difference can be said out loud.
 */
final class CodeInsights {

    private CodeInsights() {
    }

    static void register(Map<String, RuleInsight> insights) {
        quality(insights);
        performance(insights);
        maintainability(insights);
    }

    private static void quality(Map<String, RuleInsight> insights) {

        insights.put("DF-QUAL-001", RuleInsight.of(
                """
                A console write sits outside the logging configuration, so it cannot be \
                levelled, filtered, correlated with a request or shipped anywhere. In a \
                container it lands in the same stream as the structured output and makes the \
                whole stream harder to parse - which is how a real error gets missed.""",
                """
                Use the logger at the level this actually deserves. Most of these lines were \
                added to debug something that is now fixed, in which case delete them.""",
                """
                // before
                System.out.println("user = " + user);

                // after - or nothing at all
                log.debug("Resolved user {}", user.getId());""",
                85));

        insights.put("DF-QUAL-002", RuleInsight.of(
                """
                A bare stack trace on stderr has no message, no timestamp, no request id and \
                no level. The one thing you need while an incident is happening - what the \
                code was trying to do when it failed - is exactly what a stack trace does not \
                contain, and it cannot be routed or switched off either.""",
                """
                Pass the exception to the logger along with what was being attempted. The \
                logger keeps the whole trace; you add the context it cannot know.""",
                """
                // before
                catch (IOException e) {
                    e.printStackTrace();
                }

                // after
                catch (IOException e) {
                    log.error("Could not sync repository {}", repository.getFullName(), e);
                }""",
                92));

        insights.put("DF-QUAL-003", RuleInsight.of(
                """
                A marker is useful for as long as somebody remembers writing it. Left in the \
                trunk it turns into archaeology: the next reader cannot tell whether it is a \
                plan, a known limitation, or a note whose author left two years ago - so they \
                work around it rather than finish it.""",
                """
                Either finish it in this pull request, or open a ticket and put the ticket \
                reference in the comment so the note has an owner and a place to be closed.""",
                55));

        insights.put("DF-QUAL-004", RuleInsight.of(
                """
                Commented-out code reads as intent. The next person cannot tell whether it is \
                about to come back, so they work around it instead of through it. Meanwhile \
                it never compiles, never gets refactored with everything else, and slowly \
                starts describing a version of the system that no longer exists.""",
                """
                Delete it. Git already remembers, and `git log -S'the code'` will find it \
                again in seconds if it is ever wanted.""",
                80));

        insights.put("DF-QUAL-005", RuleInsight.of(
                """
                An empty handler converts a failure into a silent wrong answer. The method \
                returns as though it worked, the caller acts on that, and the actual cause \
                surfaces much later somewhere unrelated - usually as inconsistent data rather \
                than as an error, which is the expensive kind to diagnose.""",
                """
                Log it at minimum. If ignoring it is genuinely correct, say so in a comment - \
                an explained empty catch is fine, an unexplained one is indistinguishable \
                from an oversight.""",
                """
                // fine, because it says why
                catch (NumberFormatException e) {
                    // Optional header; a malformed value means "not supplied".
                }""",
                90));

        insights.put("DF-QUAL-006", RuleInsight.of(
                """
                Catching everything means catching the failures this code cannot handle \
                alongside the ones it can. A null dereference, a bad cast or an interrupt gets \
                treated as though it were a timeout, which converts a bug into a mysterious \
                retry - and the original stack is usually lost by then.""",
                """
                Catch the specific exceptions you know what to do about, and let the rest \
                reach a handler whose job is to fail loudly. A broad catch at the very top of \
                a request or a worker loop is the exception, not the rule.""",
                75));

        insights.put("DF-QUAL-010", RuleInsight.of(
                """
                Length is a proxy for how much has to be held in mind at once. Past a screen \
                or two the method almost always has several jobs, which is why it resists \
                being named, cannot be tested in pieces, and becomes the place merge \
                conflicts collect.""",
                """
                Pull out the coherent middle sections - the ones you would describe with "and \
                then it..." when explaining the method aloud. Those sections usually name \
                themselves, and the name is the documentation.""",
                72));

        insights.put("DF-QUAL-011", RuleInsight.of(
                """
                Every level of nesting is a condition the reader has to hold true while \
                reading everything inside it. At four deep, working out when a line runs means \
                reconstructing the whole stack of conditions - and that reconstruction is \
                where off-by-one and inverted-condition bugs survive review.""",
                """
                Invert the guards and return early. Each early return removes a level of \
                indentation from everything after it, and turns "when does this run" into a \
                list you read top to bottom.""",
                """
                // before
                if (user != null) {
                    if (user.isActive()) {
                        if (hasAccess(user, repo)) {
                            …
                        }
                    }
                }

                // after
                if (user == null || !user.isActive()) {
                    return;
                }
                if (!hasAccess(user, repo)) {
                    return;
                }
                …""",
                80));

        insights.put("DF-QUAL-012", RuleInsight.of(
                """
                The exception is caught and then nothing happens, so the failure becomes a \
                successful-looking return. Every caller above this point now proceeds on data \
                that was never produced, and the eventual symptom will appear somewhere with \
                no connection to this line.""",
                """
                Log it with the context of what was being attempted, rethrow it wrapped, or \
                write one line of comment explaining why swallowing it is correct here. Any \
                of the three is fine; the empty block is not.""",
                92));

        insights.put("DF-QUAL-013", RuleInsight.of(
                """
                An unexplained literal makes the reader guess. Is 86400 a day in seconds, or a \
                coincidence? And when the same value appears in three places, there is no way \
                to change it safely - you have to find the ones that mean the same thing among \
                the ones that merely look alike.""",
                """
                Give it a name that says what it is. If it is a policy rather than a fact - a \
                timeout, a page size, a retry count - it belongs in configuration instead, \
                where it can be changed without a rebuild.""",
                """
                // before
                if (age > 86400) { … }

                // after
                private static final Duration MAX_TOKEN_AGE = Duration.ofDays(1);
                if (age.compareTo(MAX_TOKEN_AGE) > 0) { … }""",
                60));

        insights.put("DF-QUAL-014", RuleInsight.of(
                """
                A one or two character name costs the reader a lookup on every use, and it \
                defeats search entirely - you cannot grep for a variable called `d`. The cost \
                lands on whoever reads the code next, which over a file's life is many more \
                people than wrote it.""",
                """
                Name it after what it holds, not its type. The genuine exception is a loop \
                index in a short loop, where `i` is a convention that carries its own \
                meaning - so this is worth ignoring when that is what it found.""",
                65));

        insights.put("DF-QUAL-015", RuleInsight.of(
                """
                A local that is assigned and never read is usually residue from a change that \
                was half finished. That makes it a question rather than a nuisance: either the \
                value was supposed to be used and a line is missing, or work is being done to \
                compute something nobody needs.""",
                """
                Work out which of the two it is before deleting it. If the value should have \
                been used, this finding has just caught a real bug; if not, removing it also \
                removes whatever it took to produce.""",
                85));

        insights.put("DF-QUAL-020", RuleInsight.of(
                """
                Duplicated logic is a correctness problem rather than a tidiness one, because \
                the copies drift. A fix goes into the one somebody was looking at, the bug \
                survives in the other, and nothing records that there was another - so it is \
                found again as a new bug months later.""",
                """
                Extract it once and call it twice. Where the copies differ slightly, \
                parameterise the difference; if that parameter turns out to be a boolean that \
                switches behaviour, the two really are different operations and should stay \
                apart.""",
                78));
    }

    private static void performance(Map<String, RuleInsight> insights) {

        insights.put("DF-PERF-001", RuleInsight.of(
                """
                An unbounded read is the classic thing that works for a year. It is fast on a \
                thousand rows, tolerable on a hundred thousand, and takes the process out of \
                memory on a million - so it fails at the worst possible moment, which is \
                shortly after the product succeeds.""",
                """
                Take a `Pageable`, or add an explicit limit and a filter. If the caller \
                genuinely needs every row - an export, a nightly job - stream it rather than \
                collecting it, so memory does not scale with the table.""",
                """
                // before
                List<PullRequest> all = repository.findAll();

                // after
                Page<PullRequest> page = repository.findAll(PageRequest.of(page, size));""",
                85));

        insights.put("DF-PERF-002", RuleInsight.of(
                """
                Compiling a regex or building an ObjectMapper costs orders of magnitude more \
                than using one. On a request path that cost is paid per call and shows up as \
                latency that no single line looks responsible for, which makes it unusually \
                hard to find by reading.""",
                """
                Hoist it into a `private static final` field, or make it a bean. Check thread \
                safety while you do: `Pattern` and `ObjectMapper` are safe to share, \
                `SimpleDateFormat` and `Matcher` are not.""",
                """
                // before - recompiled on every call
                boolean ok = Pattern.compile("^[a-z0-9-]+$").matcher(slug).matches();

                // after - compiled once
                private static final Pattern SLUG = Pattern.compile("^[a-z0-9-]+$");
                boolean ok = SLUG.matcher(slug).matches();""",
                88));

        insights.put("DF-PERF-003", RuleInsight.of(
                """
                Every column crosses the wire, including the large ones nobody read. Worse, a \
                wide select rules out the covering index that would otherwise have answered \
                the query from the index alone - so the cost is not proportional to the extra \
                columns, it is a different query plan.""",
                """
                List the columns you need, or use a projection interface so the mapping stays \
                typed. It also decouples the code from columns being added later.""",
                78));

        insights.put("DF-PERF-004", RuleInsight.of(
                """
                A fixed sleep is either too short, so the thing is not ready, or too long, so \
                latency was added for nothing. Under load it manages both at once - and the \
                thread it blocks is a thread that could have served a request.""",
                """
                Wait on the actual signal: a future, a latch, a condition variable, or a \
                polling helper with a timeout. In tests, `Awaitility` expresses "until this is \
                true, up to N seconds" directly.""",
                80));

        insights.put("DF-PERF-010", RuleInsight.of(
                """
                This is the single most common reason a page that is quick in development is \
                unusable in production. One query becomes one plus the row count, each with \
                its own network round trip, so a hundred-row list costs a hundred times the \
                latency - and the code reads perfectly reasonably, which is why it survives \
                review.""",
                """
                Fetch what the loop needs before entering it: a join fetch, an `@EntityGraph`, \
                or one batch query keyed by id that you then index into a map. The loop keeps \
                its shape; only the lookup changes.""",
                """
                // before - one query per pull request
                for (PullRequest pr : pullRequests) {
                    List<PullRequestFile> files = fileRepository.findByPullRequestId(pr.getId());
                    …
                }

                // after - one query, then map lookups
                Map<UUID, List<PullRequestFile>> byPr = fileRepository.findByPullRequestIdIn(ids)
                        .stream()
                        .collect(groupingBy(f -> f.getPullRequest().getId()));
                for (PullRequest pr : pullRequests) {
                    List<PullRequestFile> files = byPr.getOrDefault(pr.getId(), List.of());
                    …
                }""",
                88));

        insights.put("DF-PERF-011", RuleInsight.of(
                """
                `+=` on a String allocates a new string and copies everything accumulated so \
                far, on every iteration. The total work grows with the square of the output \
                length: invisible at ten iterations, dominant at ten thousand.""",
                """
                Accumulate into a `StringBuilder`, or skip the loop entirely with \
                `String.join` or a joining collector - which is usually shorter than the loop \
                it replaces.""",
                """
                // before
                String csv = "";
                for (String name : names) {
                    csv += name + ",";
                }

                // after
                String csv = String.join(",", names);""",
                88));

        insights.put("DF-PERF-012", RuleInsight.of(
                """
                Two nested loops over the same data do n squared comparisons. At a thousand \
                elements that is a million and nobody notices; at fifty thousand it is two and \
                a half billion, and the request never returns. The growth is the problem, not \
                the current timing.""",
                """
                Index one side into a `Set` or `Map` first, then look up instead of scanning. \
                That turns n squared into n, and usually makes the intent clearer as well.""",
                """
                // before - scans the whole list for each item
                for (String item : items) {
                    for (String other : existing) {
                        if (item.equals(other)) { … }
                    }
                }

                // after
                Set<String> lookup = new HashSet<>(existing);
                for (String item : items) {
                    if (lookup.contains(item)) { … }
                }""",
                75));

        insights.put("DF-PERF-013", RuleInsight.of(
                """
                An endpoint that returns a whole collection has a response size the data \
                controls and the server cannot predict. It is the unbounded-query problem plus \
                a second one: the client now has to hold everything in memory to render the \
                first ten rows.""",
                """
                Take a `Pageable` and return a page, with the page size capped server-side so \
                a caller asking for ten thousand rows gets a sensible maximum instead of an \
                outage.""",
                82));
    }

    private static void maintainability(Map<String, RuleInsight> insights) {

        insights.put("DF-MAINT-001", RuleInsight.of(
                """
                A wildcard import leaves the reader unable to tell which package a type came \
                from, and it leaves the compiler unable to tell too the day two imported \
                packages both offer the same simple name. The build then breaks for a reason \
                that is not visible in the change that broke it.""",
                """
                Let the IDE expand it to explicit imports - it is a keystroke, and the diff is \
                worth it. Static wildcard imports are worse again, because the unqualified \
                name gives no hint where to look.""",
                82));

        insights.put("DF-MAINT-002", RuleInsight.of(
                """
                A baked-in host or port works on exactly the machine it was written on. Every \
                other environment needs a rebuild to change it, and a rebuild to change a \
                hostname is how a staging deployment ends up talking to the production \
                database.""",
                """
                Read it from configuration with a sensible local default, so running it on a \
                laptop needs no setup and running it anywhere else needs no code change.""",
                """
                // before
                String base = "http://localhost:8080";

                // after
                @Value("${devflow.api.base-url:http://localhost:8080}")
                private String base;""",
                87));

        insights.put("DF-MAINT-003", RuleInsight.of(
                """
                A blanket suppression switches off checking for everything in its scope, not \
                the one thing that was noisy. The next genuine problem in that method arrives \
                silently, and because the suppression predates it, nobody connects the two.""",
                """
                Suppress the specific rule and add a one-line reason. `@SuppressWarnings` \
                takes a name; `@ts-ignore` should be `@ts-expect-error` with a comment, which \
                additionally fails once the underlying problem is fixed.""",
                80));

        insights.put("DF-MAINT-010", RuleInsight.of(
                """
                A long parameter list is hard to call correctly: two adjacent parameters of the \
                same type can be swapped and it still compiles, still runs, and quietly does \
                the wrong thing. It is also a signal - parameters that always travel together \
                usually belong to an object nobody has created yet.""",
                """
                Group the ones that belong together into a small record, which names the \
                grouping and makes the swap impossible. If most parameters are optional, a \
                builder is the better shape.""",
                76));

        insights.put("DF-MAINT-011", RuleInsight.of(
                """
                Cyclomatic complexity is the number of independent paths, which is the number \
                of test cases needed to actually cover the method. Above a dozen nobody writes \
                them all, so the uncovered paths are the rare ones - which means the bugs that \
                live there are the confusing, hard-to-reproduce kind.""",
                """
                Split on the branch that has least to do with the rest of the method. A long \
                chain of conditionals over the same value is often better as a lookup table or \
                a polymorphic call, which removes the branches rather than moving them.""",
                80));

        insights.put("DF-MAINT-012", RuleInsight.of(
                """
                A class with many collaborators is a class doing many things. It cannot be \
                tested without standing most of them up, and every one of them is an \
                independent reason for it to change. This is the shape a service has just \
                before it becomes the file everybody has to edit.""",
                """
                Look for a subset of the dependencies used only by one group of methods. That \
                subset plus those methods is a class waiting to be extracted, and the \
                extraction is usually mechanical once it is named.""",
                74));

        insights.put("DF-MAINT-020", RuleInsight.of(
                """
                File size is where other problems accumulate rather than a problem in itself, \
                but it has costs of its own: navigation stops helping, review comments lose \
                their anchor when lines move, and two people cannot work in the area without \
                conflicting.""",
                """
                Split along the seam that needs the fewest cross-references - usually a group \
                of methods sharing state that nothing else touches. If no such seam exists, \
                the size is a symptom of the design rather than the cause.""",
                70));

        insights.put("DF-MAINT-021", RuleInsight.of(
                """
                A line past the pane width forces horizontal scrolling during review, and \
                horizontal scrolling is where reviewers stop reading carefully. Side-by-side \
                diffs suffer worst, which is exactly the view most people review in.""",
                """
                Break at the operators, or lift part of the expression into a named local. The \
                name usually explains something the long line was leaving implicit.""",
                65));
    }
}
