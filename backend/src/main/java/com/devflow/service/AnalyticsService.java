package com.devflow.service;

import com.devflow.config.AnalyticsProperties;
import com.devflow.dto.AnalyticsOverviewResponse;
import com.devflow.dto.CountByLabelResponse;
import com.devflow.dto.DeveloperAnalyticsResponse;
import com.devflow.dto.DeveloperMetricResponse;
import com.devflow.dto.RepositoryAnalyticsResponse;
import com.devflow.dto.ScorePointResponse;
import com.devflow.dto.TopRuleResponse;
import com.devflow.dto.TrendPointResponse;
import com.devflow.dto.VulnerabilityCountResponse;
import com.devflow.entity.AnalysisStatus;
import com.devflow.entity.DeveloperMetric;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.FindingStatus;
import com.devflow.entity.MetricPeriod;
import com.devflow.entity.PullRequestState;
import com.devflow.entity.Repository;
import com.devflow.entity.Severity;
import com.devflow.entity.User;
import com.devflow.exception.ApiException;
import com.devflow.repository.CodeReviewRepository;
import com.devflow.repository.DeveloperMetricRepository;
import com.devflow.repository.PullRequestRepository;
import com.devflow.repository.RepositoryRepository;
import com.devflow.repository.ReviewFindingRepository;
import com.devflow.repository.SecurityFindingRepository;
import com.devflow.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * The numbers behind the dashboard, the repository analytics tab and the team page
 * (blueprint sections 10 and 12).
 *
 * <p>Everything here is a read. The aggregation itself lives in the repositories as
 * {@code group by} queries, not in loops over entities: "findings by severity" across
 * an organisation is one grouped query or it is every finding row in memory, and the
 * second one works fine right up until the demo data is replaced by real data.
 *
 * <p>Three scoping rules, and they are the whole security surface of this class:
 *
 * <ul>
 *   <li>Organisation-wide numbers come from the caller's own organisation. There is no
 *       parameter for it, so there is nothing to tamper with.</li>
 *   <li>Repository analytics go through {@code RepositoryService.requireReadAccess},
 *       the same check the repository detail page uses.</li>
 *   <li>Developer analytics are readable by anyone in the same organisation, and are a
 *       404 outside it.</li>
 * </ul>
 *
 * <p>A user with no organisation gets zeros and empty lists rather than an error. That
 * is what a freshly self-registered account looks like before an admin adds it to one,
 * and an empty dashboard reads as "nothing here yet" where a 404 reads as "broken".
 */
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final AnalyticsProperties properties;
    private final CurrentUserService currentUserService;
    private final RepositoryService repositoryService;
    private final RepositoryRepository repositoryRepository;
    private final PullRequestRepository pullRequestRepository;
    private final CodeReviewRepository codeReviewRepository;
    private final ReviewFindingRepository findingRepository;
    private final SecurityFindingRepository securityFindingRepository;
    private final DeveloperMetricRepository metricRepository;
    private final UserRepository userRepository;

    // --- Organisation overview ----------------------------------------------

    @Transactional(readOnly = true)
    public AnalyticsOverviewResponse overview() {
        User user = currentUserService.require();
        int windowDays = Math.max(1, properties.getTrendWindowDays());

        if (user.getOrganization() == null) {
            return emptyOverview(windowDays);
        }

        UUID organizationId = user.getOrganization().getId();
        Instant since = Instant.now().minus(Duration.ofDays(windowDays));

        List<CountByLabelResponse> findingsBySeverity =
                breakdown(findingRepository.countBySeverityForOrganization(organizationId), Severity.values());

        return AnalyticsOverviewResponse.builder()
                .repositories(repositoryRepository.countByOrganizationIdAndActiveTrue(organizationId))
                .developers(userRepository.countByOrganizationId(organizationId))
                .pullRequests(pullRequestRepository.countByRepository_Organization_Id(organizationId))
                .openPullRequests(pullRequestRepository
                        .countByRepository_Organization_IdAndState(organizationId, PullRequestState.OPEN))
                .mergedPullRequests(pullRequestRepository
                        .countByRepository_Organization_IdAndState(organizationId, PullRequestState.MERGED))
                .reviewsCompleted(codeReviewRepository
                        .countByPullRequest_Repository_Organization_IdAndStatus(
                                organizationId, AnalysisStatus.COMPLETED))
                // Summed from the breakdown instead of counted again. Two queries over a
                // table that is being written to can disagree, and a headline number that
                // does not match the bars underneath it looks like a bug in the page.
                .openFindings(sumOf(findingsBySeverity))
                .openSecurityFindings(securityFindingRepository
                        .countByRepository_Organization_IdAndStatus(organizationId, FindingStatus.OPEN))
                .criticalSecurityFindings(securityFindingRepository
                        .countByRepository_Organization_IdAndStatusAndSeverity(
                                organizationId, FindingStatus.OPEN, Severity.CRITICAL))
                .avgOverallScore(rounded(repositoryRepository.findAverageOverallScore(organizationId)))
                .avgSecurityScore(rounded(repositoryRepository.findAverageSecurityScore(organizationId)))
                .pullRequestsByState(breakdown(
                        pullRequestRepository.countByStateForOrganization(organizationId),
                        PullRequestState.values()))
                .findingsBySeverity(findingsBySeverity)
                .securityFindingsBySeverity(breakdown(
                        securityFindingRepository.countBySeverityForOrganization(organizationId),
                        Severity.values()))
                .topRules(findingRepository
                        .findTopRules(organizationId, PageRequest.of(0, Math.max(1, properties.getTopRules())))
                        .stream()
                        .map(TopRuleResponse::of)
                        .toList())
                .topVulnerabilities(securityFindingRepository
                        .countByVulnerabilityType(organizationId,
                                PageRequest.of(0, Math.max(1, properties.getTopVulnerabilities())))
                        .stream()
                        .map(VulnerabilityCountResponse::of)
                        .toList())
                .pullRequestsOpenedPerDay(
                        perDay(pullRequestRepository.findOpenedAtSince(organizationId, since), windowDays))
                .avgMergeTimeHours(avgHours(pullRequestRepository.findMergeDurations(organizationId, since)))
                .avgAnalysisDurationMs(codeReviewRepository.findAverageDurationMs(organizationId))
                .windowDays(windowDays)
                .generatedAt(Instant.now())
                .build();
    }

    /**
     * The overview for an account that belongs to no organisation.
     *
     * <p>The breakdowns are still zero-filled rather than left empty, so the charts
     * render their axes and legends and the page looks the same shape it will once
     * there is data in it.
     */
    private AnalyticsOverviewResponse emptyOverview(int windowDays) {
        return AnalyticsOverviewResponse.builder()
                .pullRequestsByState(breakdown(List.of(), PullRequestState.values()))
                .findingsBySeverity(breakdown(List.of(), Severity.values()))
                .securityFindingsBySeverity(breakdown(List.of(), Severity.values()))
                .topRules(List.of())
                .topVulnerabilities(List.of())
                .pullRequestsOpenedPerDay(perDay(List.of(), windowDays))
                .windowDays(windowDays)
                .generatedAt(Instant.now())
                .build();
    }

    // --- One repository ------------------------------------------------------

    @Transactional(readOnly = true)
    public RepositoryAnalyticsResponse forRepository(UUID repositoryId) {
        Repository repository = repositoryService.requireReadAccess(repositoryId);

        return RepositoryAnalyticsResponse.builder()
                .repositoryId(repository.getId())
                .fullName(repository.getFullName())
                .overallScore(repository.getOverallScore())
                .qualityScore(repository.getCodeQualityScore())
                .securityScore(repository.getSecurityScore())
                .performanceScore(repository.getPerformanceScore())
                .maintainabilityScore(repository.getMaintainabilityScore())
                .pullRequests(pullRequestRepository.countByRepositoryId(repositoryId))
                .openPullRequests(pullRequestRepository
                        .countByRepositoryIdAndState(repositoryId, PullRequestState.OPEN))
                .reviewsCompleted(codeReviewRepository
                        .countByPullRequest_Repository_IdAndStatus(repositoryId, AnalysisStatus.COMPLETED))
                .openFindings(findingRepository
                        .countByCodeReview_PullRequest_Repository_IdAndStatus(repositoryId, FindingStatus.OPEN))
                .openSecurityFindings(securityFindingRepository
                        .countByRepositoryIdAndStatus(repositoryId, FindingStatus.OPEN))
                .criticalSecurityFindings(securityFindingRepository
                        .countByRepositoryIdAndStatusAndSeverity(
                                repositoryId, FindingStatus.OPEN, Severity.CRITICAL))
                .avgPullRequestScore(round2(pullRequestRepository.findAverageOverallScore(repositoryId)))
                .openEffortMinutes(asLong(findingRepository.sumOpenEffortMinutes(repositoryId)))
                .findingsByCategory(breakdown(
                        findingRepository.countByCategoryForRepository(repositoryId),
                        FindingCategory.values()))
                .scoreHistory(codeReviewRepository.findScoreHistory(repositoryId).stream()
                        .map(ScorePointResponse::of)
                        .toList())
                .lastAnalyzedAt(repository.getLastAnalyzedAt())
                .generatedAt(Instant.now())
                .build();
    }

    // --- One developer -------------------------------------------------------

    @Transactional(readOnly = true)
    public DeveloperAnalyticsResponse forDeveloper(UUID userId, MetricPeriod periodType) {
        User caller = currentUserService.require();
        User subject = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("Developer not found"));
        requireSameOrganization(caller, subject);

        int windowCount = Math.max(1, properties.getDeveloperHistoryWindows());
        LocalDate to = periodType.startOf(LocalDate.now());
        LocalDate from = periodType.minusWindows(to, windowCount - 1);

        // Repository-scoped rows are dropped: they are the same activity counted once
        // per repository, so including them alongside the organisation-wide row would
        // double every total on the page. Reading getRepository() does not trigger a
        // lazy load when the foreign key is null - Hibernate answers from the key.
        List<DeveloperMetric> windows = metricRepository
                .findByUserIdAndPeriodTypeAndPeriodStartBetweenOrderByPeriodStartAsc(userId, periodType, from, to)
                .stream()
                .filter(metric -> metric.getRepository() == null)
                .toList();

        return DeveloperAnalyticsResponse.builder()
                .userId(subject.getId())
                .userName(subject.getName())
                .email(subject.getEmail())
                .avatarUrl(subject.getAvatarUrl())
                .periodType(periodType)
                .from(from)
                .to(periodType.endOf(to))
                .windows(windows.stream().map(DeveloperMetricResponse::fromEntity).toList())
                .pullRequestsOpened(sum(windows, DeveloperMetric::getPullRequestsOpened))
                .pullRequestsMerged(sum(windows, DeveloperMetric::getPullRequestsMerged))
                .pullRequestsReviewed(sum(windows, DeveloperMetric::getPullRequestsReviewed))
                .linesAdded(sum(windows, DeveloperMetric::getLinesAdded))
                .linesDeleted(sum(windows, DeveloperMetric::getLinesDeleted))
                .commitsCount(sum(windows, DeveloperMetric::getCommitsCount))
                .findingsIntroduced(sum(windows, DeveloperMetric::getFindingsIntroduced))
                .findingsResolved(sum(windows, DeveloperMetric::getFindingsResolved))
                .criticalFindings(sum(windows, DeveloperMetric::getCriticalFindings))
                .securityFindings(sum(windows, DeveloperMetric::getSecurityFindings))
                .avgQualityScore(mean(windows, DeveloperMetric::getAvgQualityScore))
                .avgSecurityScore(mean(windows, DeveloperMetric::getAvgSecurityScore))
                .avgMergeTimeHours(mean(windows, DeveloperMetric::getAvgMergeTimeHours))
                .avgProductivityScore(meanInt(windows, DeveloperMetric::getProductivityScore))
                .generatedAt(Instant.now())
                .build();
    }

    /**
     * Everyone in an organisation may read everyone else's metrics.
     *
     * <p>Deliberate rather than an oversight: the team page already ranks the whole
     * organisation, so hiding the detail behind the ranking would be theatre. Across
     * organisations it answers 404 rather than 403, matching {@code RepositoryService}
     * - a 403 confirms that the account exists.
     */
    private void requireSameOrganization(User caller, User subject) {
        if (caller.getId().equals(subject.getId())) {
            return;
        }
        UUID callerOrganization = caller.getOrganization() == null ? null : caller.getOrganization().getId();
        UUID subjectOrganization = subject.getOrganization() == null ? null : subject.getOrganization().getId();

        // Two nulls do not match. An account with no organisation can only read itself,
        // or every other unassigned account in the instance would be readable.
        if (callerOrganization == null || !callerOrganization.equals(subjectOrganization)) {
            throw ApiException.notFound("Developer not found");
        }
    }

    // --- Team leaderboard ----------------------------------------------------

    /**
     * The most recent leaderboard for the requested window size.
     *
     * <p>The window is resolved before it is queried, so the page shows the last real
     * ranking rather than an empty table while the current window is still waiting for
     * the nightly rollup. The rows carry their own {@code periodStart}, so the UI can
     * say which window it is showing.
     */
    @Transactional(readOnly = true)
    public List<DeveloperMetricResponse> leaderboard(MetricPeriod periodType) {
        User user = currentUserService.require();
        if (user.getOrganization() == null) {
            return List.of();
        }

        UUID organizationId = user.getOrganization().getId();
        LocalDate window = metricRepository.findLatestWindowStart(
                organizationId, periodType, periodType.startOf(LocalDate.now()));
        if (window == null) {
            return List.of();
        }

        return metricRepository.findLeaderboard(organizationId, periodType, window).stream()
                .map(DeveloperMetricResponse::fromEntity)
                .toList();
    }

    // --- Shaping helpers -----------------------------------------------------

    /**
     * Turns {@code [enum, count]} rows into one entry per enum constant, in
     * declaration order, zeros included.
     *
     * <p>Emitting the absent constants matters more than it looks. A severity chart
     * whose bars and colours shift depending on which severities happen to exist this
     * week cannot be compared with the same chart from last week, and the colour that
     * meant CRITICAL yesterday means MEDIUM today.
     *
     * <p>Values the enum no longer has - rows written before a rename - are appended
     * rather than dropped, because a breakdown that silently loses rows stops adding
     * up to the total printed above it.
     */
    private List<CountByLabelResponse> breakdown(List<Object[]> rows, Enum<?>[] constants) {
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : rows) {
            if (row.length >= 2 && row[0] != null) {
                counts.merge(String.valueOf(row[0]), asLong(row[1]), Long::sum);
            }
        }

        List<CountByLabelResponse> result = new ArrayList<>(constants.length);
        for (Enum<?> constant : constants) {
            result.add(CountByLabelResponse.of(constant.name(), counts.remove(constant.name())));
        }
        counts.forEach((label, count) -> result.add(CountByLabelResponse.of(label, count)));
        return result;
    }

    /**
     * Buckets timestamps into one point per day of the window, zeros included.
     *
     * <p>Bucketed in the server's zone. That is a simplification and the honest one:
     * the alternative is taking the browser's offset as a parameter, at which point a
     * team spread over three time zones sees three different charts of the same week
     * and nobody can tell which is right.
     */
    private List<TrendPointResponse> perDay(List<Instant> timestamps, int windowDays) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        LocalDate first = today.minusDays(windowDays - 1L);

        Map<LocalDate, Long> counts = new HashMap<>();
        for (Instant at : timestamps) {
            if (at != null) {
                counts.merge(at.atZone(zone).toLocalDate(), 1L, Long::sum);
            }
        }

        List<TrendPointResponse> points = new ArrayList<>(windowDays);
        for (LocalDate day = first; !day.isAfter(today); day = day.plusDays(1)) {
            points.add(TrendPointResponse.of(day, counts.getOrDefault(day, 0L)));
        }
        return points;
    }

    /**
     * Mean open-to-merge time in hours, or null when nothing merged in the window.
     *
     * <p>Summed as whole minutes and divided once at the end, rather than accumulating
     * fractional hours: forty pull requests that each took exactly two hours should
     * average to 2.0, not to 1.9999999999.
     */
    private Double avgHours(List<Object[]> openedAndMerged) {
        long totalMinutes = 0L;
        int counted = 0;
        for (Object[] row : openedAndMerged) {
            if (row.length >= 2 && row[0] instanceof Instant opened && row[1] instanceof Instant merged) {
                totalMinutes += Duration.between(opened, merged).toMinutes();
                counted++;
            }
        }
        return counted == 0 ? null : round2(totalMinutes / 60.0 / counted);
    }

    private long sumOf(List<CountByLabelResponse> breakdown) {
        return breakdown.stream().mapToLong(CountByLabelResponse::getCount).sum();
    }

    private int sum(List<DeveloperMetric> windows, ToIntFunction<DeveloperMetric> field) {
        return windows.stream().mapToInt(field).sum();
    }

    /** Mean over the windows that have a value, or null when none of them does. */
    private Double mean(List<DeveloperMetric> windows, Function<DeveloperMetric, Double> field) {
        OptionalDouble average = windows.stream()
                .map(field)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average();
        return average.isPresent() ? round2(average.getAsDouble()) : null;
    }

    private Integer meanInt(List<DeveloperMetric> windows, Function<DeveloperMetric, Integer> field) {
        OptionalDouble average = windows.stream()
                .map(field)
                .filter(Objects::nonNull)
                .mapToInt(Integer::intValue)
                .average();
        return average.isPresent() ? (int) Math.round(average.getAsDouble()) : null;
    }

    private long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    /** A mean score as an integer, or null when there was nothing to average. */
    private Integer rounded(Double value) {
        return value == null ? null : (int) Math.round(value);
    }

    /**
     * Two decimal places, so the JSON carries 4.27 rather than 4.266666666666667.
     *
     * <p>Rounded here and not in the UI because every client would otherwise have to
     * agree on how to round it, and a mean lead time is not meaningful past the second
     * decimal anyway.
     */
    private Double round2(Double value) {
        return value == null ? null : Math.round(value * 100.0) / 100.0;
    }
}
