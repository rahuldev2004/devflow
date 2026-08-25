package com.devflow.analysis.rule;

import com.devflow.analysis.AnalysisRule;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Language;
import com.devflow.entity.Severity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The quality, performance and maintainability rules that are recognisable from
 * the text of a single line (blueprint section 8).
 *
 * <p>The split against the AST rules is not about language support - it is about
 * what the check needs to know. "This line prints to stdout" is a fact about the
 * text. "This method is 80 lines long" or "this query is inside a loop" are facts
 * about structure, and guessing at structure with a regex produces a rule that is
 * wrong often enough to be ignored. Those live in {@code analysis.rule.ast}.
 *
 * <p>Severities here are deliberately low. A leftover {@code console.log} is worth
 * mentioning and is not worth blocking a merge over, and a tool that marks
 * everything HIGH conveys nothing by marking anything HIGH.
 *
 * @see SecurityRuleCatalog for the security half
 */
@Configuration
public class PatternRuleCatalog {

    /** JVM-family languages, for rules about Java/Kotlin idioms specifically. */
    private static final Set<Language> JVM = Set.of(Language.JAVA, Language.KOTLIN);

    /** Languages where a stray {@code print} is a leftover rather than the point. */
    private static final Set<Language> APPLICATION_CODE = Set.of(
            Language.JAVA, Language.KOTLIN, Language.JAVASCRIPT, Language.TYPESCRIPT,
            Language.PYTHON, Language.GO, Language.RUBY, Language.PHP,
            Language.CSHARP, Language.CPP, Language.C, Language.RUST, Language.SWIFT);

    /**
     * Test trees. Debug prints, sleeps and broad catches are all normal there, and
     * reporting them is how a rule earns a permanent mute.
     */
    private static final Pattern TEST_PATH = Pattern.compile(
            "(?i)(?:^|/)(?:test|tests|spec|specs|__tests__|__mocks__|fixtures?|e2e|cypress|benchmarks?)s?/"
                    + "|(?i)(?:Test|Tests|Spec|IT)\\.(?:java|kt|py|js|ts|tsx|go|rb|cs)$"
                    + "|(?i)\\.(?:test|spec)\\.(?:js|jsx|ts|tsx)$"
                    + "|(?i)(?:^|/)(?:test_|conftest)");

    /**
     * Scripts, build files and entry points, where writing to stdout <em>is</em> the
     * output.
     */
    private static final Pattern SCRIPT_PATH = Pattern.compile(
            "(?i)(?:^|/)(?:scripts?|tools?|bin|gradle|migrations?)/"
                    + "|(?i)(?:^|/)(?:Main|main|cli|manage|setup|conftest)\\.\\w+$");

    // --- Quality -------------------------------------------------------------

    @Bean
    public AnalysisRule debugOutputRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-QUAL-001")
                .category(FindingCategory.QUALITY)
                .severity(Severity.LOW)
                .description("Debug output left in the code")
                .title("Remove the debug output")
                .message("`%s` writes straight to the console. It bypasses the log "
                        + "configuration, so it cannot be filtered by level, routed, or "
                        + "switched off in production - and it is invisible to whatever "
                        + "aggregates the real logs.")
                .suggestion("Use the logger at the level this actually deserves, or delete the "
                        + "line if it was only there while you were debugging.")
                .patterns(List.of(
                        Pattern.compile("(System\\.(?:out|err)\\.print(?:ln|f)?)\\s*\\("),
                        Pattern.compile("(console\\.(?:log|debug|dir|trace|info))\\s*\\("),
                        Pattern.compile("^\\s*(debugger)\\s*;?\\s*$"),
                        Pattern.compile("\\b(var_dump|print_r|dd)\\s*\\("),
                        Pattern.compile("^\\s*(pp?rint)\\s*\\(.*\\)\\s*$")))
                .languages(APPLICATION_CODE)
                .pathExclusion(Pattern.compile(TEST_PATH.pattern() + "|" + SCRIPT_PATH.pattern()))
                .exclusions(List.of(
                        // A deliberate banner or usage message, and the logger's own plumbing.
                        Pattern.compile("(?i)(?:usage:|--help|printUsage|banner|System\\.exit|appender|ConsoleHandler)")))
                .confidence(88)
                .effortMinutes(3)
                .maxMatchesPerFile(5)
                .build());
    }

    @Bean
    public AnalysisRule printStackTraceRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-QUAL-002")
                .category(FindingCategory.QUALITY)
                .severity(Severity.MEDIUM)
                .description("Exception printed instead of logged")
                .title("Log this exception properly")
                .message("`%s` sends the stack trace to stderr with no message, no timestamp and "
                        + "no context. When this fires in production nobody will know which "
                        + "request caused it, and the error tracker will never see it.")
                .suggestion("Pass the exception to the logger - `log.error(\"Could not sync {}\", "
                        + "id, e)` - so the trace arrives with the context that makes it "
                        + "diagnosable. If the failure is expected and harmless, say so in a "
                        + "comment and log at debug.")
                .patterns(List.of(
                        Pattern.compile("(\\.printStackTrace)\\s*\\(\\s*\\)"),
                        Pattern.compile("(traceback\\.print_exc)\\s*\\(")))
                .languages(Set.of(Language.JAVA, Language.KOTLIN, Language.PYTHON))
                .pathExclusion(TEST_PATH)
                .confidence(92)
                .effortMinutes(8)
                .build());
    }

    @Bean
    public AnalysisRule unfinishedWorkMarkerRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-QUAL-003")
                .category(FindingCategory.QUALITY)
                .severity(Severity.INFO)
                .description("TODO / FIXME / HACK marker")
                .title("Unfinished work marked in this file")
                .message("`%s` marks work that was left for later. That is fine in a branch and "
                        + "less fine on the default branch, where these markers routinely "
                        + "outlive the person who wrote them.")
                .suggestion("Either finish it in this pull request, or open a ticket and put the "
                        + "ticket number in the comment so it is findable later.")
                .patterns(List.of(
                        Pattern.compile("\\b(TODO|FIXME|HACK|XXX|BUG|REFACTOR|DEPRECATED)\\b\\s*[:(\\-\\s]")))
                .exclusions(List.of(
                        // Already tracked, or the rule's own vocabulary in a linter config.
                        Pattern.compile("(?i)(?:[A-Z]{2,}-\\d+|#\\d{2,}|issues?/\\d+|eslint|sonar|checkstyle|noqa)")))
                // Always in a comment; skipping comments would mean skipping the rule.
                .includeComments(true)
                .confidence(95)
                .effortMinutes(0)
                .maxMatchesPerFile(4)
                .build());
    }

    @Bean
    public AnalysisRule commentedOutCodeRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-QUAL-004")
                .category(FindingCategory.QUALITY)
                .severity(Severity.LOW)
                .description("Commented-out code")
                .title("Delete the commented-out code")
                .message("This looks like code that was commented out rather than removed "
                        + "(`%s`). It cannot be compiled, tested or refactored, so it drifts out "
                        + "of date silently - and the next reader has to guess whether it is a "
                        + "hint, a rollback, or forgotten.")
                .suggestion("Delete it. Git already remembers it, and `git log -S` will find it "
                        + "if it is ever wanted again.")
                .patterns(List.of(
                        // A comment whose content ends the way a statement does.
                        Pattern.compile("^\\s*(?://|#)\\s*\\S.*[;{]\\s*$"),
                        // A commented-out control structure.
                        Pattern.compile("^\\s*(?://|#)\\s*(?:if|while|for|switch|catch)\\s*\\([^)]*\\)\\s*\\{?\\s*$"),
                        // A stranded closing brace.
                        Pattern.compile("^\\s*//\\s*\\}\\s*\\)?\\s*;?\\s*$"),
                        // A commented-out declaration.
                        Pattern.compile("^\\s*//\\s*(?:public|private|protected|function|const|let|var|def|class)\\s+\\w"),
                        Pattern.compile("^\\s*#\\s*(?:def|class|import|from|print)\\s*[(\\w]")))
                .exclusions(List.of(
                        // Licence headers, and comments that merely contain a URL or a
                        // code example.
                        Pattern.compile("(?i)(?:copyright|licen[sc]e|SPDX|https?://|@param|@return|e\\.g\\.|for example)")))
                .languages(APPLICATION_CODE)
                .includeComments(true)
                .confidence(65)
                .effortMinutes(2)
                .maxMatchesPerFile(4)
                .build());
    }

    @Bean
    public AnalysisRule swallowedExceptionRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-QUAL-005")
                .category(FindingCategory.QUALITY)
                .severity(Severity.MEDIUM)
                .description("Exception caught and discarded")
                .title("Do not discard this exception")
                .message("The handler here is empty (`%s`). The failure happens, nothing is "
                        + "recorded, and execution continues as if it had not - which turns one "
                        + "clear error into a confusing wrong result somewhere later.")
                .suggestion("At minimum log it. If ignoring it is genuinely correct, write the "
                        + "reason in a comment inside the block: the next reader cannot tell a "
                        + "deliberate empty catch from a forgotten one.")
                .patterns(List.of(
                        Pattern.compile("(catch\\s*\\([^)]*\\)\\s*\\{\\s*\\})"),
                        Pattern.compile("(except[^:]*:\\s*pass)\\s*$"),
                        Pattern.compile("(rescue[^\\n]*;?\\s*end)\\s*$")))
                // Java is deliberately absent: EmptyCatchRule owns it via the syntax
                // tree, which sees the multi-line case this regex cannot. Both would
                // mean two findings on the same line for the one-line case.
                .languages(Set.of(Language.KOTLIN, Language.JAVASCRIPT, Language.TYPESCRIPT,
                        Language.PYTHON, Language.RUBY, Language.PHP, Language.CSHARP,
                        Language.CPP, Language.C, Language.SWIFT))
                .confidence(90)
                .effortMinutes(10)
                .build());
    }

    @Bean
    public AnalysisRule broadExceptionCatchRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-QUAL-006")
                .category(FindingCategory.QUALITY)
                .severity(Severity.LOW)
                .description("Overly broad exception catch")
                .title("Narrow this catch clause")
                .message("`%s` catches everything, including the failures this code cannot "
                        + "meaningfully handle - a bug in the block, an interrupt, or an "
                        + "out-of-memory condition. Catching `Throwable` also catches `Error`, "
                        + "which is almost never recoverable.")
                .suggestion("Catch the specific exceptions you know how to handle and let the "
                        + "rest propagate. A broad catch is defensible at a top-level boundary "
                        + "(a request handler, a worker loop) - and there it should be logged "
                        + "and commented as such.")
                .patterns(List.of(
                        Pattern.compile("(catch\\s*\\(\\s*(?:java\\.lang\\.)?Throwable\\b)"),
                        Pattern.compile("^\\s*(except\\s*:)\\s*$"),
                        Pattern.compile("(except\\s+BaseException\\b)")))
                .languages(APPLICATION_CODE)
                .pathExclusion(TEST_PATH)
                .confidence(80)
                .effortMinutes(15)
                .build());
    }

    // --- Performance ---------------------------------------------------------

    @Bean
    public AnalysisRule unboundedQueryRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-PERF-001")
                .category(FindingCategory.PERFORMANCE)
                .severity(Severity.MEDIUM)
                .description("Query with no limit")
                .title("Bound this query")
                .message("`%s` loads every row. It is fine against today's data and gets slower "
                        + "every day the table grows, until one request holds the whole table in "
                        + "memory at once. This kind of bug ships green and fails in production "
                        + "months later.")
                .suggestion("Take a `Pageable`, or add an explicit limit and a filter. If you "
                        + "really do need every row - a nightly rollup, say - stream it or read "
                        + "it in pages rather than materialising a list.")
                .patterns(List.of(
                        Pattern.compile("(\\.findAll\\s*\\(\\s*\\))"),
                        Pattern.compile("(\\.(?:findBy|getAll|listAll)\\w*\\s*\\(\\s*\\))\\s*(?!.*(?:Pageable|limit|top|first))"),
                        Pattern.compile("(?i)(\\.objects\\.all\\s*\\(\\s*\\))"),
                        Pattern.compile("(?i)(SELECT\\s+\\*\\s+FROM\\s+\\w+\\s*[\"';]?\\s*$)")))
                .exclusions(List.of(
                        // Reference tables are small and bounded by design, and a count
                        // does not materialise rows.
                        Pattern.compile("(?i)(?:count|exists|Pageable|PageRequest|\\.stream\\(\\)|limit"
                                + "|role|permission|config|setting|enum|lookup|type|status|currenc)")))
                .pathExclusion(TEST_PATH)
                .confidence(70)
                .effortMinutes(25)
                .maxMatchesPerFile(5)
                .build());
    }

    @Bean
    public AnalysisRule recreatedExpensiveObjectRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-PERF-002")
                .category(FindingCategory.PERFORMANCE)
                .severity(Severity.MEDIUM)
                .description("Expensive object rebuilt on every call")
                .title("Hoist this object out of the method")
                .message("`%s` is constructed here rather than reused. Compiling a regex or "
                        + "building a mapper is orders of magnitude more expensive than using "
                        + "one, so on a hot path this dominates the work the method actually "
                        + "does.")
                .suggestion("Make it a `private static final` field, or a singleton bean. Note "
                        + "the exception: `SimpleDateFormat` is not thread-safe and must not be "
                        + "shared - replace it with `DateTimeFormatter`, which is.")
                .patterns(List.of(
                        Pattern.compile("(Pattern\\.compile)\\s*\\("),
                        Pattern.compile("(new\\s+ObjectMapper)\\s*\\(\\s*\\)"),
                        Pattern.compile("(new\\s+SimpleDateFormat)\\s*\\("),
                        Pattern.compile("(new\\s+(?:Gson|GsonBuilder|XmlMapper|Yaml)\\b)"),
                        Pattern.compile("(DocumentBuilderFactory\\.newInstance)\\s*\\(")))
                .exclusions(List.of(
                        // A field declaration is the fix, not the problem.
                        Pattern.compile("\\bstatic\\b|\\b(?:private|public|protected)\\s+final\\b|@Bean|companion\\s+object")))
                .languages(JVM)
                .pathExclusion(TEST_PATH)
                .confidence(75)
                .effortMinutes(15)
                .build());
    }

    @Bean
    public AnalysisRule selectStarRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-PERF-003")
                .category(FindingCategory.PERFORMANCE)
                .severity(Severity.LOW)
                .description("SELECT * instead of named columns")
                .title("Name the columns you need")
                .message("`%s` fetches every column, including the large ones you are not using. "
                        + "It also makes the query's result shape depend on the table's, so "
                        + "adding a column silently changes what this code receives.")
                .suggestion("List the columns explicitly. Beyond the transfer cost, a narrow "
                        + "column list is what lets the database answer from an index without "
                        + "touching the row at all.")
                .patterns(List.of(
                        Pattern.compile("(?i)(SELECT\\s+\\*)\\s+FROM\\b")))
                .exclusions(List.of(
                        // COUNT(*) reads no columns, and a subquery existence check is idiomatic.
                        Pattern.compile("(?i)(?:count\\s*\\(|exists\\s*\\(\\s*select)")))
                .pathExclusion(TEST_PATH)
                .confidence(85)
                .effortMinutes(15)
                .maxMatchesPerFile(5)
                .build());
    }

    @Bean
    public AnalysisRule sleepForCoordinationRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-PERF-004")
                .category(FindingCategory.PERFORMANCE)
                .severity(Severity.LOW)
                .description("Sleep used to wait for something")
                .title("Wait on the condition, not the clock")
                .message("`%s` blocks the thread for a fixed time. If it is waiting for "
                        + "something to become ready, the duration is either too short (and it "
                        + "fails under load) or too long (and it wastes the difference on every "
                        + "call) - usually both, on different machines.")
                .suggestion("Wait on the actual signal: a future, a latch, a condition variable, "
                        + "or a poll with backoff and a timeout. Sleeping is defensible for "
                        + "rate-limit backoff, where the delay itself is the point.")
                .patterns(List.of(
                        Pattern.compile("(Thread\\.sleep)\\s*\\("),
                        Pattern.compile("(time\\.sleep)\\s*\\("),
                        Pattern.compile("(?:await\\s+)?(new\\s+Promise\\s*\\(\\s*\\w+\\s*=>\\s*setTimeout)")))
                .exclusions(List.of(
                        // Backoff and shutdown grace periods are legitimate sleeps.
                        Pattern.compile("(?i)(?:backoff|retry|rate.?limit|throttle|shutdown|graceful|poll|jitter)")))
                .languages(APPLICATION_CODE)
                .pathExclusion(Pattern.compile(TEST_PATH.pattern() + "|" + SCRIPT_PATH.pattern()))
                .confidence(72)
                .effortMinutes(30)
                .build());
    }

    // --- Maintainability -----------------------------------------------------

    @Bean
    public AnalysisRule wildcardImportRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-MAINT-001")
                .category(FindingCategory.MAINTAINABILITY)
                .severity(Severity.LOW)
                .description("Wildcard import")
                .title("Import the types you use")
                .message("`%s` imports a whole package. The reader can no longer tell where a "
                        + "type comes from, and adding a class to either package can change "
                        + "which one a name resolves to - a compile break, or worse, a silent "
                        + "switch to a different class with the same name.")
                .suggestion("Let the IDE expand it to explicit imports. Static wildcard imports "
                        + "in test files are the usual accepted exception.")
                .patterns(List.of(
                        Pattern.compile("^\\s*(import\\s+(?!static\\b)[\\w.]+\\.\\*\\s*;)")))
                .languages(JVM)
                .pathExclusion(TEST_PATH)
                .confidence(95)
                .effortMinutes(5)
                .maxMatchesPerFile(3)
                .build());
    }

    @Bean
    public AnalysisRule hardcodedEnvironmentValueRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-MAINT-002")
                .category(FindingCategory.MAINTAINABILITY)
                .severity(Severity.MEDIUM)
                .description("Environment-specific value hardcoded")
                .title("Move this value into configuration")
                .message("`%s` is baked into the source. It works on the machine it was written "
                        + "on and needs a code change plus a deploy to work anywhere else - "
                        + "which is how a build passes CI and then cannot reach anything in "
                        + "staging.")
                .suggestion("Read it from configuration with a sensible local default, so the "
                        + "same artifact runs in every environment. Absolute paths under a home "
                        + "directory are worth removing even locally: they break for the next "
                        + "person who checks out the repository.")
                .patterns(List.of(
                        Pattern.compile("(?i)([\"'](?:https?|ws|jdbc:\\w+)://(?:localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0|\\d+\\.\\d+\\.\\d+\\.\\d+)[^\"']*[\"'])"),
                        Pattern.compile("([\"']/(?:Users|home)/[^\"'/]+/[^\"']*[\"'])"),
                        Pattern.compile("([\"'][A-Z]:\\\\\\\\?[^\"']*[\"'])"),
                        Pattern.compile("(?i)([\"']https?://[\\w.-]*(?:staging|preprod|uat|dev|internal|corp)\\.[\\w.-]+[^\"']*[\"'])")))
                .exclusions(List.of(
                        // Defaults, docs, and the local-development configuration itself
                        // are all meant to contain these.
                        Pattern.compile("(?i)(?:\\$\\{|:-|@Value|getenv|process\\.env|default(?:Value)?\\s*[=:]"
                                + "|example\\.(?:com|org)|schema|xmlns|w3\\.org|namespace|@see|@link)")))
                .languages(APPLICATION_CODE)
                .pathExclusion(Pattern.compile(TEST_PATH.pattern() + "|(?i)(?:^|/)(?:application-(?:dev|local|test)|docker-compose)"))
                .confidence(78)
                .effortMinutes(20)
                .maxMatchesPerFile(5)
                .build());
    }

    @Bean
    public AnalysisRule blanketSuppressionRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-MAINT-003")
                .category(FindingCategory.MAINTAINABILITY)
                .severity(Severity.LOW)
                .description("Blanket warning suppression")
                .title("Narrow or justify this suppression")
                .message("`%s` switches off checking for everything below it, not just the one "
                        + "thing that was inconvenient. The next real problem on those lines will "
                        + "be silently permitted, and nobody will find out from the tooling.")
                .suggestion("Suppress the specific rule and add a one-line reason. `@ts-ignore` "
                        + "in particular has a narrower replacement: `@ts-expect-error` fails the "
                        + "build once the underlying error is gone, so the suppression cannot "
                        + "outlive its cause.")
                .patterns(List.of(
                        Pattern.compile("(@SuppressWarnings\\s*\\(\\s*[\"']all[\"']\\s*\\))"),
                        Pattern.compile("(@ts-ignore)\\b"),
                        Pattern.compile("(eslint-disable)(?!-next-line\\s+\\S)"),
                        Pattern.compile("(#\\s*noqa)\\s*$"),
                        Pattern.compile("(#\\s*type:\\s*ignore)\\s*$"),
                        Pattern.compile("(//\\s*NOSONAR)")))
                .includeComments(true)
                .pathExclusion(TEST_PATH)
                .confidence(85)
                .effortMinutes(15)
                .maxMatchesPerFile(4)
                .build());
    }
}
