package com.devflow.entity;

import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/** Rollup window for {@code developer_metrics}. */
public enum MetricPeriod {

    DAILY,
    WEEKLY,
    MONTHLY;

    /**
     * Normalises a date to the first day of the period it falls in, so repeated
     * rollups for the same window overwrite instead of duplicating.
     */
    public LocalDate startOf(LocalDate date) {
        return switch (this) {
            case DAILY -> date;
            case WEEKLY -> date.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            case MONTHLY -> date.withDayOfMonth(1);
        };
    }

    public LocalDate endOf(LocalDate date) {
        return switch (this) {
            case DAILY -> date;
            case WEEKLY -> startOf(date).plusDays(6);
            case MONTHLY -> date.with(TemporalAdjusters.lastDayOfMonth());
        };
    }

    /**
     * Steps back a whole number of windows, landing on a window start.
     *
     * <p>Here rather than at the call site because {@code minusDays(7 * n)} is right
     * for WEEKLY and wrong for MONTHLY, and a caller that gets it wrong produces a
     * chart with a duplicated or missing bar rather than an error.
     */
    public LocalDate minusWindows(LocalDate date, int windows) {
        LocalDate start = startOf(date);
        return switch (this) {
            case DAILY -> start.minusDays(windows);
            case WEEKLY -> start.minusWeeks(windows);
            case MONTHLY -> start.minusMonths(windows);
        };
    }
}
