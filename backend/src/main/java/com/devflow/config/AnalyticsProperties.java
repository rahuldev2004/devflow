package com.devflow.config;

import com.devflow.entity.MetricPeriod;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Analytics window sizes ({@code devflow.analytics}, blueprint section 12).
 *
 * <p>Configurable because the right window depends on how much history exists. A
 * fresh install with two weeks of data wants a fortnight on the x-axis; a team two
 * years in wants a quarter. Hard-coding thirty means the first group sees mostly
 * empty space and the second sees a chart that ends before their release cycle does.
 *
 * <p>The two {@code top} limits exist to keep a query bounded rather than to trim a
 * display. "The rules that fire most" over a large organisation is thousands of
 * grouped rows, and the page shows ten.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "devflow.analytics")
public class AnalyticsProperties {

    /** Days covered by the activity trend and the merge-time average. */
    private int trendWindowDays = 30;

    private int topRules = 10;

    private int topVulnerabilities = 8;

    /** How many rollup windows a developer's history goes back. */
    private int developerHistoryWindows = 12;

    /**
     * When the {@code developer_metrics} rollup runs. Six fields - Spring's cron has a
     * seconds column, so a five-field expression copied from crontab will not start.
     *
     * <p>02:20 rather than 02:00: everything else on a machine is scheduled on the hour.
     */
    private String rollupCron = "0 20 2 * * *";

    /**
     * Which window sizes to roll up. All three by default, because they answer different
     * questions - daily for "what happened yesterday", monthly for a review cycle - and
     * a window that was never rolled up cannot be back-filled from the others.
     */
    private List<MetricPeriod> rollupPeriods = List.of(
            MetricPeriod.DAILY, MetricPeriod.WEEKLY, MetricPeriod.MONTHLY);

    /**
     * The weighted activity count that a window has to reach for full throughput credit
     * in the productivity score, where a merge counts double.
     *
     * <p>Configurable because cadence is the one part of the formula that legitimately
     * differs between teams: a default of twelve suits a week, and leaving it fixed
     * would peg a team doing two large releases a month near the floor forever.
     */
    private int productivityThroughputTarget = 12;
}
