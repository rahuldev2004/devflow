package com.devflow.service;

import com.devflow.config.AnalyticsProperties;
import com.devflow.entity.MetricPeriod;
import com.devflow.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Drives the scheduled {@code developer_metrics} rollup (blueprint sections 12 and 14).
 *
 * <p>The team and developer pages ask for months of history across every developer.
 * Computing that per request means scanning every pull request and finding on every page
 * load, so it is computed once per night and read back as rows.
 *
 * <p>Not transactional, and that is the point of the split with
 * {@link DeveloperMetricWriter}: each user's row commits on its own, one failure costs one
 * row, and no transaction is held open across an organisation's worth of queries. The
 * writer has to be a different bean for that to work at all - {@code @Transactional} is
 * proxy-applied, so a loop calling it on {@code this} would run outside any transaction.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MetricsRollupService {

    private final AnalyticsProperties properties;
    private final UserRepository userRepository;
    private final DeveloperMetricWriter writer;

    @Scheduled(cron = "${devflow.analytics.rollup-cron}")
    public void scheduled() {
        rollup(LocalDate.now());
    }

    /**
     * Recomputes every configured window around {@code anchor}, for every account.
     *
     * <p>Two windows per period: the one {@code anchor} falls in, and the one before it.
     * A job that runs after midnight would otherwise only ever see the current window
     * empty - the 02:20 run on Tuesday recomputes Tuesday, and without the second pass
     * nothing ever comes back to Monday after Monday's work happened.
     *
     * <p>Public and taking a date so that the demo seeder can populate history directly
     * instead of waiting for a scheduled run, and so a support question about one day's
     * numbers can be answered by recomputing that day.
     *
     * @return how many rows were written
     */
    public int rollup(LocalDate anchor) {
        List<MetricPeriod> periods = properties.getRollupPeriods();
        if (periods == null || periods.isEmpty()) {
            log.warn("Metrics rollup skipped: devflow.analytics.rollup-periods is empty");
            return 0;
        }

        List<UUID> userIds = userRepository.findAllIds();
        long startedAt = System.nanoTime();
        int written = 0;
        int failed = 0;

        for (MetricPeriod period : periods) {
            for (LocalDate window : List.of(period.minusWindows(anchor, 1), period.startOf(anchor))) {
                for (UUID userId : userIds) {
                    try {
                        if (writer.write(userId, period, window)) {
                            written++;
                        }
                    } catch (RuntimeException e) {
                        // Logged and skipped rather than rethrown: the remaining users
                        // have nothing to do with whatever went wrong here, and a rollup
                        // that abandons the organisation over one row is worse than one
                        // that reports a gap.
                        failed++;
                        log.warn("Rollup failed for user {} ({} window starting {}): {}",
                                userId, period, window, e.getMessage());
                    }
                }
            }
        }

        log.info("Metrics rollup at {}: {} row(s) written for {} user(s) over {} period(s) in {} ms{}",
                anchor, written, userIds.size(), periods.size(),
                (System.nanoTime() - startedAt) / 1_000_000L,
                failed == 0 ? "" : ", " + failed + " failed");
        return written;
    }
}
