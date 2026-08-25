package com.devflow.service;

import com.devflow.analysis.AnalysisPipeline;
import com.devflow.config.AnalyticsProperties;
import com.devflow.config.DemoProperties;
import com.devflow.dto.ConnectRepositoryRequest;
import com.devflow.dto.RepositoryResponse;
import com.devflow.entity.MemberRole;
import com.devflow.entity.Organization;
import com.devflow.entity.PullRequest;
import com.devflow.entity.Repository;
import com.devflow.entity.RepositoryMember;
import com.devflow.entity.ReviewTrigger;
import com.devflow.entity.Role;
import com.devflow.entity.User;
import com.devflow.integration.github.GitHubClient;
import com.devflow.integration.github.dto.GitHubPullRequestDto;
import com.devflow.integration.github.dto.GitHubRepositoryDto;
import com.devflow.integration.github.dto.GitHubUserDto;
import com.devflow.repository.OrganizationRepository;
import com.devflow.repository.RepositoryMemberRepository;
import com.devflow.repository.RepositoryRepository;
import com.devflow.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Fills an empty database with a working demo (blueprint section 24).
 *
 * <p>What this exists to avoid: a first run that ends on an empty dashboard, with the
 * reader expected to connect a repository, wait for a webhook that cannot arrive, and
 * imagine the rest. The seed produces the whole shape of the product - an organisation,
 * six repositories, forty-odd pull requests, a completed analysis per pull request with
 * real findings and real scores, and a few weeks of rolled-up developer history - from a
 * standing start with no Docker, no Postgres, no GitHub app and no API keys.
 *
 * <h2>Everything here is real except the inputs</h2>
 *
 * <p>Nothing below writes a score, a finding or a metric row by hand. The repositories
 * come through {@link RepositoryService#connect}, the pull requests through
 * {@link PullRequestSyncService}, the reviews through the real {@link AnalysisPipeline}
 * and the history through {@link MetricsRollupService} - the same four paths a live
 * installation uses. Only the far end is substituted: {@code MockGitHubClient} answers
 * from JSON fixtures instead of api.github.com.
 *
 * <p>That is the difference between a demo and a mockup. Every number on every screen was
 * computed by the code that will compute it in production, so a wrong number here is a
 * real bug and not a typo in a fixture - and the analyzer's rules are being exercised
 * against nine source files with deliberately planted defects rather than asserted about.
 *
 * <h2>Ordering, and why it is not arbitrary</h2>
 *
 * <ol>
 *   <li><b>Organisation, then people.</b> Every account shares one organisation, because
 *       the analytics queries scope by the caller's organisation - a developer with none
 *       would sign in to a working app with empty charts.</li>
 *   <li><b>People before pull requests.</b> {@code PullRequestSyncService} links an author
 *       by {@code githubUsername}, resolving to null when no row matches. Import first and
 *       every pull request is permanently authored by nobody, which empties the Team page
 *       for reasons nothing on screen explains.</li>
 *   <li><b>Analysis after the sync.</b> The analyzer reads {@code pull_request_files}, and
 *       a pull request with no files on record is skipped rather than scored.</li>
 *   <li><b>Rollup last.</b> It aggregates pull requests and findings, so it has to run
 *       after both exist.</li>
 * </ol>
 *
 * <h2>What is deliberately not seeded</h2>
 *
 * <p>The audit trail. Its rows are written by an aspect on the controllers, so a seed that
 * calls services directly produces none - and that is the right outcome rather than a gap
 * to paper over. An audit log whose first page is machine-generated activity from before
 * anyone signed in is a log that has been taught to lie. The first real entry is the
 * demo administrator's own sign-in, which is one click away.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "devflow.demo", name = "enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    /** The owner of the fixture repositories, reused as the organisation name. */
    private static final String ORGANISATION = "acme-corp";

    private final DemoProperties properties;
    private final AnalyticsProperties analyticsProperties;

    private final OrganizationRepository organizationRepository;
    private final UserRepository userRepository;
    private final RepositoryRepository repositoryRepository;
    private final RepositoryMemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;

    private final GitHubClient gitHubClient;
    private final RepositoryService repositoryService;
    private final PullRequestSyncService syncService;
    private final MetricsRollupService rollupService;

    /**
     * The analyzer, if one is installed.
     *
     * <p>An {@code ObjectProvider} for the same reason {@code AnalysisJobProcessor} uses
     * one: the pipeline is a separate bean that a deployment could conceivably do without,
     * and a demo seed is the last thing that should stop the application from starting.
     */
    private final ObjectProvider<AnalysisPipeline> analysisPipeline;

    /**
     * Runs once, on startup, before the application reports itself ready.
     *
     * <p>{@code ApplicationRunner} rather than a listener on {@code ApplicationReadyEvent}
     * on purpose: this holds the "Started DevFlowApplication" line until the data is in
     * place, so the log never claims the app is up while the dashboard would still be
     * empty. The cost is a slower start, which is what the progress lines are for.
     */
    @Override
    public void run(ApplicationArguments args) {
        // The one guard, and it is deliberately coarse: if there is a single account in
        // this database, something other than this method has been here, and guessing
        // which half of the seed is missing is worse than leaving it alone. The dev
        // profile uses create-drop, so a crash mid-seed is recovered by restarting.
        long existing = userRepository.count();
        if (existing > 0) {
            log.info("Demo seed skipped: {} account(s) already present", existing);
            return;
        }

        long startedAt = System.nanoTime();
        log.info("Seeding demo data - repositories: {}, pull request budget: {}, analyze: {}, rollup: {}",
                properties.getRepositories(), properties.getPullRequests(),
                properties.isAnalyze(), properties.isRollup());

        try {
            seed();
            log.info("Demo seed finished in {}s. Sign in as {} / {}",
                    elapsedSeconds(startedAt), properties.getAdminEmail(), properties.getPassword());
        } catch (RuntimeException e) {
            // Never fatal. A half-seeded demo is still explorable, and an application that
            // refuses to start because its sample data failed is strictly worse than one
            // that starts with less of it.
            log.error("Demo seed failed after {}s - the application is running with whatever was written: {}",
                    elapsedSeconds(startedAt), e.getMessage(), e);
        }
    }

    private void seed() {
        List<GitHubRepositoryDto> remotes = selectRepositories();
        if (remotes.isEmpty()) {
            log.warn("Demo seed has nothing to do: the GitHub client reported no repositories");
            return;
        }

        Map<String, List<GitHubPullRequestDto>> pullRequests = readPullRequests(remotes);
        Organization organization = organizationRepository.save(
                Organization.builder().name(ORGANISATION).build());
        List<User> cast = createCast(organization, pullRequests);

        User admin = cast.stream()
                .filter(user -> user.getRole() == Role.ADMIN)
                .findFirst()
                // Only reachable if the configured admin email matches no fixture author.
                // The first account is still an organisation member, so connecting as them
                // produces a working demo with a differently-named owner.
                .orElse(cast.get(0));

        // The rest of the seed calls services that resolve "who is doing this" from the
        // security context, exactly as they do behind a request. Impersonating the seeded
        // administrator is what makes those calls legal; the finally block is what stops
        // the impersonation leaking onto whichever thread runs next.
        authenticateAs(admin);
        try {
            List<Repository> connected = connectRepositories(remotes, cast);
            List<UUID> imported = importPullRequests(connected, pullRequests);
            if (properties.isAnalyze()) {
                analyze(imported);
            }
        } finally {
            SecurityContextHolder.clearContext();
        }

        if (properties.isRollup()) {
            backfillMetrics();
        }
    }

    // --- The cast ------------------------------------------------------------

    /**
     * The repositories to connect, in fixture order, capped by configuration.
     *
     * <p>A cap rather than a requirement: asking for twenty when the fixtures hold six
     * gives six, because the alternative is an exception thrown at startup over a number
     * nobody chose deliberately.
     */
    private List<GitHubRepositoryDto> selectRepositories() {
        // The token is ignored by the mock client, and a live client here would be
        // authenticating as an account that has not linked GitHub - which is the same
        // null it would resolve for any other unlinked user.
        List<GitHubRepositoryDto> all = gitHubClient.listUserRepositories(null);
        int wanted = Math.min(Math.max(properties.getRepositories(), 0), all.size());
        return all.subList(0, wanted);
    }

    /**
     * Every repository's pull requests, read once and kept.
     *
     * <p>Read up front because the same lists answer two questions - who the people are,
     * and which pull requests to import - and the people have to exist before the import
     * starts. Ordered, so that a reduced budget produces the same demo twice.
     */
    private Map<String, List<GitHubPullRequestDto>> readPullRequests(List<GitHubRepositoryDto> remotes) {
        Map<String, List<GitHubPullRequestDto>> byRepository = new LinkedHashMap<>();
        for (GitHubRepositoryDto remote : remotes) {
            byRepository.put(remote.getFullName(),
                    gitHubClient.listPullRequests(remote.getFullName(), "all", null));
        }
        return byRepository;
    }

    /**
     * One account per human who authored a fixture pull request.
     *
     * <p>Derived from the pull requests rather than from a list in this file, so the people
     * on the Team page are exactly the people with work attached to them. An account with
     * no pull requests renders as a row of zeroes, which reads as a bug in the metrics.
     *
     * <p>Bots are skipped. {@code dependabot[bot]} authors real pull requests in the
     * fixtures and should keep authoring them - {@code authorLogin} is stored as a string
     * for precisely this case - but it is not a developer, and putting it on a page that
     * ranks people by productivity measures a robot against humans and calls the robot
     * hard-working.
     */
    private List<User> createCast(Organization organization,
                                 Map<String, List<GitHubPullRequestDto>> pullRequests) {
        Map<String, GitHubUserDto> authors = new LinkedHashMap<>();
        pullRequests.values().stream()
                .flatMap(List::stream)
                .map(GitHubPullRequestDto::getUser)
                .filter(author -> author != null && author.getLogin() != null)
                .filter(author -> !isBot(author))
                .forEach(author -> authors.putIfAbsent(author.getLogin(), author));

        List<User> created = new ArrayList<>();
        for (GitHubUserDto author : authors.values()) {
            String email = author.getEmail() != null && !author.getEmail().isBlank()
                    ? author.getEmail()
                    // A fixture author with no address still needs a unique one, since email
                    // is the login identifier. Derived from the login so it stays stable.
                    : author.getLogin().toLowerCase(Locale.ROOT) + "@devflow.invalid";

            created.add(userRepository.save(User.builder()
                    .name(author.getName() != null ? author.getName() : author.getLogin())
                    .email(email)
                    .passwordHash(passwordEncoder.encode(properties.getPassword()))
                    .role(roleFor(email))
                    // The join between a fixture author and this row. PullRequestSyncService
                    // matches on it, and the OAuth flow matches on it too - so signing in
                    // with a real GitHub account of the same login adopts the seeded row.
                    .githubUsername(author.getLogin())
                    .githubId(author.getId() == null ? null : String.valueOf(author.getId()))
                    .avatarUrl(author.getAvatarUrl())
                    .organization(organization)
                    .build()));
        }

        log.info("Seeded {} account(s) in organisation '{}', all with password '{}'",
                created.size(), organization.getName(), properties.getPassword());
        return created;
    }

    private boolean isBot(GitHubUserDto author) {
        return "Bot".equalsIgnoreCase(author.getType()) || author.getLogin().endsWith("[bot]");
    }

    /**
     * The three configured addresses get the three roles the UI actually distinguishes;
     * everyone else is a developer.
     *
     * <p>All three exist so that the gates can be checked by signing in rather than by
     * reading the code: the audit log is ADMIN-only, connecting a repository is not
     * something a VIEWER may do, and both of those are claims worth being able to test.
     */
    private Role roleFor(String email) {
        if (email.equalsIgnoreCase(properties.getAdminEmail())) {
            return Role.ADMIN;
        }
        if (email.equalsIgnoreCase(properties.getViewerEmail())) {
            return Role.VIEWER;
        }
        return Role.DEVELOPER;
    }

    private void authenticateAs(User user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        user.getEmail(), null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))));
    }

    // --- Repositories --------------------------------------------------------

    /**
     * Connects each repository through the real service, then gives the other accounts
     * memberships on it.
     *
     * <p>{@code syncPullRequests} is off because the import is driven below against a
     * budget; the webhook registration is left on, so the Repositories page shows the
     * connected state a live installation would have. Registering it costs nothing here -
     * the mock client hands back an id without a network call.
     *
     * <p>One failure loses one repository. A fixture the client cannot answer for should
     * not cost the other five.
     */
    private List<Repository> connectRepositories(List<GitHubRepositoryDto> remotes, List<User> cast) {
        List<Repository> connected = new ArrayList<>();

        for (GitHubRepositoryDto remote : remotes) {
            try {
                // Setters rather than a builder: this DTO is deserialised from a request
                // body, so it has none - and giving it one would need @Builder.Default on
                // both flags below or the builder would quietly default them to false.
                ConnectRepositoryRequest request = new ConnectRepositoryRequest();
                request.setFullName(remote.getFullName());
                request.setCreateWebhook(true);
                request.setSyncPullRequests(false);

                RepositoryResponse response = repositoryService.connect(request);

                Repository repository = repositoryRepository.findById(response.getId()).orElseThrow();
                addMembers(repository, cast);
                connected.add(repository);
            } catch (RuntimeException e) {
                log.warn("Demo seed could not connect {}: {}", remote.getFullName(), e.getMessage());
            }
        }

        log.info("Connected {}/{} demo repositories", connected.size(), remotes.size());
        return connected;
    }

    /**
     * Membership rows for everyone except the connector, who {@code connect} already made
     * an OWNER.
     *
     * <p>Written directly because there is no public API for adding a member - the only
     * path that creates one today is connecting a repository. They are not decoration:
     * only an ADMIN sees an organisation's repositories without them, so without these
     * rows the seeded developer and viewer sign in to an app with nothing in it.
     */
    private void addMembers(Repository repository, List<User> cast) {
        for (User user : cast) {
            if (memberRepository.existsByRepositoryIdAndUserId(repository.getId(), user.getId())) {
                continue;
            }
            memberRepository.save(RepositoryMember.builder()
                    .repository(repository)
                    .user(user)
                    .role(memberRoleFor(user))
                    .build());
        }
    }

    /**
     * A member role per account, chosen so the members list exercises all four.
     *
     * <p>The seeded developer maintains; the other engineers contribute; the viewer reads.
     * Which is also how the repository would actually be set up, and it means the four
     * badge colours on that list have been looked at by somebody.
     */
    private MemberRole memberRoleFor(User user) {
        if (user.getRole() == Role.VIEWER) {
            return MemberRole.VIEWER;
        }
        return user.getEmail().equalsIgnoreCase(properties.getDeveloperEmail())
                ? MemberRole.MAINTAINER
                : MemberRole.CONTRIBUTOR;
    }

    // --- Pull requests -------------------------------------------------------

    /**
     * Imports pull requests round-robin across the repositories, up to the budget.
     *
     * <p>Round-robin rather than repository-by-repository so that a reduced budget still
     * touches every repository. Draining the first one first would leave four of six
     * connected and empty, which looks like a broken import rather than a smaller demo.
     *
     * @return the ids of the imported pull requests, in import order
     */
    private List<UUID> importPullRequests(List<Repository> repositories,
                                          Map<String, List<GitHubPullRequestDto>> byRepository) {
        int budget = Math.max(properties.getPullRequests(), 0);
        List<UUID> imported = new ArrayList<>();
        int deepest = byRepository.values().stream().mapToInt(List::size).max().orElse(0);

        for (int index = 0; index < deepest && imported.size() < budget; index++) {
            for (Repository repository : repositories) {
                if (imported.size() >= budget) {
                    break;
                }
                List<GitHubPullRequestDto> candidates =
                        byRepository.getOrDefault(repository.getFullName(), List.of());
                if (index >= candidates.size()) {
                    continue;
                }

                int number = candidates.get(index).getNumber();
                try {
                    // The id overload, not the entity one: this loop is outside any
                    // transaction, so the entity above is detached and its lazy
                    // organisation proxy cannot be touched. Re-reading the row inside the
                    // sync's own transaction is what that overload exists for.
                    PullRequest synced = syncService.syncPullRequest(repository.getId(), number, null);
                    imported.add(synced.getId());
                } catch (RuntimeException e) {
                    log.warn("Demo seed could not import {}#{}: {}",
                            repository.getFullName(), number, e.getMessage());
                }
            }
        }

        log.info("Imported {} pull request(s) across {} repositories", imported.size(), repositories.size());
        return imported;
    }

    /**
     * Runs the real analyzer over every imported pull request.
     *
     * <p>The expensive half of the seed, and the half that produces almost everything the
     * UI draws: the five scores, the findings, the security findings, the AI summary when a
     * reviewer is installed. {@code DEMO} as the trigger so that the reviews are
     * distinguishable from the ones a webhook or a person will produce later - the pull
     * request page labels it, and nothing else in the app can write that value.
     *
     * <p>Sequential on the startup thread, deliberately. Handing forty jobs to the queue
     * would return immediately and leave the dashboard filling in for the next half minute,
     * which is the state that makes a first run look broken.
     */
    private void analyze(List<UUID> pullRequestIds) {
        AnalysisPipeline pipeline = analysisPipeline.getIfAvailable();
        if (pipeline == null) {
            log.warn("Demo seed skipped analysis: no AnalysisPipeline bean is installed");
            return;
        }

        long startedAt = System.nanoTime();
        int analysed = 0;
        for (UUID pullRequestId : pullRequestIds) {
            try {
                pipeline.analyze(pullRequestId, ReviewTrigger.DEMO);
                analysed++;
                // Every tenth, because forty lines of progress is not progress. Silence
                // for half a minute during startup is what looks like a hang.
                if (analysed % 10 == 0) {
                    log.info("Analysed {}/{} pull requests...", analysed, pullRequestIds.size());
                }
            } catch (RuntimeException e) {
                log.warn("Demo seed could not analyse pull request {}: {}", pullRequestId, e.getMessage());
            }
        }

        log.info("Analysed {}/{} pull requests in {}s", analysed, pullRequestIds.size(), elapsedSeconds(startedAt));
    }

    // --- History -------------------------------------------------------------

    /**
     * Backfills {@code developer_metrics} so the Team and Analytics pages have history.
     *
     * <p>These pages read rolled-up windows rather than live counts - that is the whole
     * point of the table - so without this they are empty next to a dashboard full of
     * data, which is the one inconsistency a reader cannot explain to themselves.
     *
     * <p>Each {@code rollup} call covers the window its anchor falls in and the one before
     * it, per period, so filling a range means walking a series of anchors:
     *
     * <ul>
     *   <li><b>Daily</b>, one anchor per day back {@code developer-history-windows} days,
     *       because the developer panel draws exactly that many windows and a gap in that
     *       series reads as a day nobody worked.</li>
     *   <li><b>Weekly</b>, one anchor per week over the same count of weeks. That also
     *       covers every monthly window in the span, since each anchor does the month it
     *       lands in and the month before.</li>
     * </ul>
     *
     * <p>The horizon is the fixtures' own age - a little under nine weeks - rather than the
     * twelve windows the UI can show. Anchors past the oldest pull request are cheap and
     * harmless: the writer finds nothing and stores no row, which is the correct answer for
     * a week before the demo organisation existed.
     *
     * <p>The daily anchors redundantly recompute the same weekly and monthly windows the
     * weekly anchors do. Idempotent, and left alone on purpose: reimplementing the rollup's
     * own loop here to save a few hundred aggregate queries against an in-memory database
     * would mean the seed no longer exercises the code the scheduler runs.
     */
    private void backfillMetrics() {
        long startedAt = System.nanoTime();
        int windows = Math.max(analyticsProperties.getDeveloperHistoryWindows(), 1);
        LocalDate today = LocalDate.now();

        List<LocalDate> anchors = new ArrayList<>();
        for (int day = 0; day <= windows; day++) {
            anchors.add(today.minusDays(day));
        }
        for (int week = 1; week <= windows; week++) {
            anchors.add(today.minusWeeks(week));
        }

        int rows = 0;
        for (LocalDate anchor : anchors) {
            try {
                rows += rollupService.rollup(anchor);
            } catch (RuntimeException e) {
                log.warn("Demo seed could not roll up metrics for {}: {}", anchor, e.getMessage());
            }
        }

        log.info("Rolled up {} developer metric row(s) across {} anchors in {}s",
                rows, anchors.size(), elapsedSeconds(startedAt));
    }

    private String elapsedSeconds(long startedAt) {
        return "%.1f".formatted((System.nanoTime() - startedAt) / 1_000_000_000.0);
    }
}
