package com.devflow.service;

import com.devflow.config.AnalyticsProperties;
import com.devflow.entity.DeveloperMetric;
import com.devflow.entity.FindingStatus;
import com.devflow.entity.MetricPeriod;
import com.devflow.entity.PullRequest;
import com.devflow.repository.CodeReviewRepository;
import com.devflow.repository.DeveloperMetricRepository;
import com.devflow.repository.PullRequestRepository;
import com.devflow.repository.ReviewFindingRepository;
import com.devflow.repository.SecurityFindingRepository;
import com.devflow.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * Computes and stores one {@code developer_metrics} row: one user, one window.
 *
 * <p>A separate bean from {@link MetricsRollupService} because {@code @Transactional} is
 * applied by a proxy, so a loop calling a transactional method on itself gets no
 * transaction at all. Splitting it also gives the property that matters for a nightly
 * job: each user commits independently, so one bad row costs one row instead of the
 * whole night's work.
 *
 * <p>Only the organisation-wide row (null repository) is written. Per-repository rows are
 * the same activity sliced differently, and the pages that exist ask for the total; the
 * column stays because the schema is from the blueprint and slicing is a later feature,
 * not because the rollup half-supports it.
 */
@Service
@RequiredArgsConstructor
public class DeveloperMetricWriter {

    /**
     * Critical findings in one window that take the cleanliness term to zero.
     *
     * <p>A constant rather than a property: unlike cadence, "five criticals is a bad
     * window" does not vary by team, and a configurable tolerance is a configurable
     * definition of bad.
     */
    private static final int CRITICAL_TOLERANCE = 5;

    private final AnalyticsProperties properties;
    private final UserRepository userRepository;
    private final PullRequestRepository pullRequestRepository;
    private final CodeReviewRepository codeReviewRepository;
    private final ReviewFindingRepository findingRepository;
    private final SecurityFindingRepository securityFindingRepository;
    private final DeveloperMetricRepository metricRepository;

    /**
     * Recomputes one user's window from scratch and returns whether a row was written.
     *
     * <p>Recomputed rather than incremented. An incremental counter drifts the first time
     * a webhook is redelivered or an analysis is re-run, and a metric that drifts is
     * worse than no metric because nobody knows when to stop trusting it.
     *
     * <p>Upserted by explicit lookup: the unique constraint on
     * {@code (user, repository, period_type, period_start)} does not protect these rows,
     * because SQL treats the null repository as distinct from itself.
     */
    @Transactional
    public boolean write(UUID userId, MetricPeriod periodType, LocalDate anchor) {
        LocalDate start = periodType.startOf(anchor);
        LocalDate end = periodType.endOf(anchor);

        // Same zone as the day bucketing in AnalyticsService. Both have to agree, or a
        // developer's daily rows and the dashboard's daily chart disagree by a few hours
        // of activity at every boundary.
        ZoneId zone = ZoneId.systemDefault();
        Instant from = start.atStartOfDay(zone).toInstant();
        Instant to = end.plusDays(1).atStartOfDay(zone).toInstant();

        List<PullRequest> opened = pullRequestRepository.findOpenedByAuthorInWindow(userId, from, to);
        List<PullRequest> merged = pullRequestRepository.findMergedByAuthorInWindow(userId, from, to);
        long reviewed = codeReviewRepository.countTriggeredByInWindow(userId, from, to);

        DeveloperMetric metric = metricRepository
                .findByUserIdAndRepositoryIsNullAndPeriodTypeAndPeriodStart(userId, periodType, start)
                .orElse(null);

        if (opened.isEmpty() && merged.isEmpty() && reviewed == 0) {
            if (metric == null) {
                // Nothing happened and nothing was ever recorded. Writing a zero row per
                // user per window would grow the table by the size of the organisation
                // every night and tell the team page nothing a missing row does not.
                return false;
            }
            // A row exists but the activity behind it is gone - a pull request was
            // deleted, or an author was reassigned. Zero it rather than leaving a
            // number with nothing under it.
        }

        if (metric == null) {
            metric = DeveloperMetric.builder()
                    // A reference, not a fetch: only the foreign key is needed, and the
                    // rollup walks every account in the instance.
                    .user(userRepository.getReferenceById(userId))
                    .periodType(periodType)
                    .periodStart(start)
                    .build();
        }

        metric.setPeriodEnd(end);
        metric.setPullRequestsOpened(opened.size());
        metric.setPullRequestsMerged(merged.size());
        metric.setPullRequestsReviewed((int) reviewed);
        metric.setLinesAdded(sum(opened, PullRequest::getAdditions));
        metric.setLinesDeleted(sum(opened, PullRequest::getDeletions));
        metric.setCommitsCount(sum(opened, PullRequest::getCommitsCount));
        metric.setFindingsIntroduced(sum(opened, PullRequest::getFindingsCount));
        metric.setFindingsResolved((int) findingRepository
                .countByAuthorInWindow(userId, from, to, FindingStatus.RESOLVED));
        metric.setCriticalFindings(sum(opened, PullRequest::getCriticalFindingsCount));
        metric.setSecurityFindings((int) securityFindingRepository
                .countByAuthorInWindow(userId, from, to));
        metric.setAvgQualityScore(mean(opened, PullRequest::getQualityScore));
        metric.setAvgSecurityScore(mean(opened, PullRequest::getSecurityScore));
        metric.setAvgMergeTimeHours(avgHours(merged, PullRequest::getOpenedAt, PullRequest::getMergedAt));
        metric.setAvgReviewTurnaroundHours(
                avgHours(opened, PullRequest::getOpenedAt, PullRequest::getFirstReviewedAt));
        metric.setProductivityScore(productivityScore(metric));

        metricRepository.save(metric);
        return true;
    }

    /**
     * A 0-100 composite of throughput, quality and critical findings.
     *
     * <p>A trend indicator, not a ranking of people, and the UI labels it that way. The
     * weights are code rather than configuration on purpose: a score whose weights differ
     * per deployment cannot be explained to the person it is about. Only the throughput a
     * team considers a full window varies, and that is the one part that is configurable.
     *
     * <p>Throughput saturates instead of growing without limit. Uncapped, a developer
     * merging thirty one-line pull requests outscores everyone else, and a metric that
     * rewards that will get exactly that.
     */
    private int productivityScore(DeveloperMetric metric) {
        int target = Math.max(1, properties.getProductivityThroughputTarget());

        // A merge counts double: opening a pull request is intent, landing it is the work.
        double activity = metric.getPullRequestsMerged() * 2.0
                + metric.getPullRequestsOpened()
                + metric.getPullRequestsReviewed();
        double throughput = Math.min(1.0, activity / target);

        // Neutral for a window with nothing analysed. Zero would punish a developer for
        // the analyser not having run; full marks would reward them for it.
        double quality = metric.getAvgQualityScore() == null
                ? 0.7
                : clamp(metric.getAvgQualityScore() / 100.0);
        double cleanliness = 1.0 - Math.min(1.0, metric.getCriticalFindings() / (double) CRITICAL_TOLERANCE);

        return (int) Math.round(100.0 * (0.45 * throughput + 0.40 * quality + 0.15 * cleanliness));
    }

    private int sum(List<PullRequest> pullRequests, ToIntFunction<PullRequest> field) {
        return pullRequests.stream().mapToInt(field).sum();
    }

    /** Mean of the pull requests that carry the score, or null when none does. */
    private Double mean(List<PullRequest> pullRequests, Function<PullRequest, Integer> field) {
        int total = 0;
        int counted = 0;
        for (PullRequest pullRequest : pullRequests) {
            Integer value = field.apply(pullRequest);
            if (value != null) {
                total += value;
                counted++;
            }
        }
        return counted == 0 ? null : round2(total / (double) counted);
    }

    /**
     * Mean interval in hours between two timestamps, over the rows that have both.
     *
     * <p>Rows missing either end are skipped rather than counted as zero: an open pull
     * request has no merge time, and treating that as instantaneous would make a team
     * with a growing backlog look faster every week.
     */
    private Double avgHours(List<PullRequest> pullRequests,
                            Function<PullRequest, Instant> startField,
                            Function<PullRequest, Instant> endField) {
        long totalMinutes = 0L;
        int counted = 0;
        for (PullRequest pullRequest : pullRequests) {
            Instant startedAt = startField.apply(pullRequest);
            Instant endedAt = endField.apply(pullRequest);
            if (startedAt != null && endedAt != null && !endedAt.isBefore(startedAt)) {
                totalMinutes += Duration.between(startedAt, endedAt).toMinutes();
                counted++;
            }
        }
        return counted == 0 ? null : round2(totalMinutes / 60.0 / counted);
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private Double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
