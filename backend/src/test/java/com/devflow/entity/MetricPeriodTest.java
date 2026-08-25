package com.devflow.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rollup window arithmetic.
 *
 * <p>Twenty lines of date maths that every number on the team and analytics pages is
 * built on, and the kind of code where a wrong answer does not look wrong. A window
 * that is off by a day produces a chart with a plausible shape and the wrong values in
 * it; a window start that is not normalised produces a second row for the same week, so
 * the page shows thirteen weeks where twelve exist and the extra one is a partial.
 *
 * <p>Fixed dates rather than {@code LocalDate.now()}, so the suite gives the same answer
 * in June as it does on a Sunday in August. The anchor is Wednesday 19 August 2026, in a
 * month that starts on a Saturday and ends on a Monday - which is the case where a naive
 * implementation and a correct one disagree.
 */
class MetricPeriodTest {

    /** A Wednesday. Its week is Mon 17 - Sun 23; its month is Sat 1 - Mon 31. */
    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 8, 19);

    @Test
    @DisplayName("startOf normalises to the first day of the window")
    void startOfNormalises() {
        assertEquals(WEDNESDAY, MetricPeriod.DAILY.startOf(WEDNESDAY));
        assertEquals(LocalDate.of(2026, 8, 17), MetricPeriod.WEEKLY.startOf(WEDNESDAY), "the Monday before");
        assertEquals(LocalDate.of(2026, 8, 1), MetricPeriod.MONTHLY.startOf(WEDNESDAY));
    }

    @Test
    @DisplayName("endOf closes the window on its last day")
    void endOfClosesTheWindow() {
        assertEquals(WEDNESDAY, MetricPeriod.DAILY.endOf(WEDNESDAY));
        assertEquals(LocalDate.of(2026, 8, 23), MetricPeriod.WEEKLY.endOf(WEDNESDAY), "the following Sunday");
        assertEquals(LocalDate.of(2026, 8, 31), MetricPeriod.MONTHLY.endOf(WEDNESDAY));
    }

    @Test
    @DisplayName("a week starts on Monday, and a Monday starts its own week")
    void weeksRunMondayToSunday() {
        LocalDate monday = LocalDate.of(2026, 8, 17);
        LocalDate sunday = LocalDate.of(2026, 8, 23);

        // previousOrSame, not previous: a rollup anchored on a Monday must recompute that
        // Monday's own week, not the one that ended the day before.
        assertEquals(monday, MetricPeriod.WEEKLY.startOf(monday));
        assertEquals(monday, MetricPeriod.WEEKLY.startOf(sunday), "Sunday belongs to the week that opened it");
        assertEquals(sunday, MetricPeriod.WEEKLY.endOf(monday));
    }

    @Test
    @DisplayName("month length is the real one, not thirty days")
    void monthsHaveTheirOwnLengths() {
        // 2026 is not a leap year, so this is the 28th. Adding a month and stepping back a
        // day - the other obvious implementation - gets it right here and wrong in 2028.
        assertEquals(LocalDate.of(2026, 2, 28), MetricPeriod.MONTHLY.endOf(LocalDate.of(2026, 2, 10)));
        assertEquals(LocalDate.of(2026, 8, 31), MetricPeriod.MONTHLY.endOf(LocalDate.of(2026, 8, 1)));
    }

    @Test
    @DisplayName("minusWindows steps whole windows, not fixed numbers of days")
    void minusWindowsStepsWholeWindows() {
        assertEquals(LocalDate.of(2026, 8, 14), MetricPeriod.DAILY.minusWindows(WEDNESDAY, 5));
        assertEquals(LocalDate.of(2026, 8, 3), MetricPeriod.WEEKLY.minusWindows(WEDNESDAY, 2));
        // Three months back from August is May, which minusDays(90) would not have found.
        assertEquals(LocalDate.of(2026, 5, 1), MetricPeriod.MONTHLY.minusWindows(WEDNESDAY, 3));
    }

    @Test
    @DisplayName("a month-end anchor still yields a clean window start")
    void monthEndAnchorsDoNotLeakClamping() {
        // The input class where month arithmetic goes wrong. LocalDate.minusMonths clamps
        // the day - 31 March back one month is 28 February, not the 31st that does not
        // exist - and the risk is that the clamped day survives into a period_start. It
        // cannot here, because the step runs from a normalised date, but it is worth a test
        // that fails loudly if anyone reorders those two lines.
        assertEquals(LocalDate.of(2026, 2, 1), MetricPeriod.MONTHLY.minusWindows(LocalDate.of(2026, 3, 31), 1));
        assertEquals(LocalDate.of(2026, 4, 1), MetricPeriod.MONTHLY.minusWindows(LocalDate.of(2026, 5, 31), 1));
        assertEquals(LocalDate.of(2026, 1, 1), MetricPeriod.MONTHLY.minusWindows(LocalDate.of(2026, 3, 31), 2));
    }

    @Test
    @DisplayName("minusWindows crosses a year boundary")
    void minusWindowsCrossesYears() {
        // Monday 5 January 2026. The week before it is in the previous year, and the ISO
        // week numbering around new year is exactly where hand-rolled arithmetic breaks.
        assertEquals(LocalDate.of(2025, 12, 29), MetricPeriod.WEEKLY.minusWindows(LocalDate.of(2026, 1, 5), 1));
        assertEquals(LocalDate.of(2025, 12, 1), MetricPeriod.MONTHLY.minusWindows(LocalDate.of(2026, 1, 15), 1));
    }

    @Test
    @DisplayName("zero windows back is the current window's start")
    void zeroWindowsIsTheCurrentWindow() {
        // The rollup asks for the anchor's own window and the one before it as
        // minusWindows(anchor, 0) and minusWindows(anchor, 1). If zero were anything but
        // the current window, every scheduled run would skip a window silently.
        for (MetricPeriod period : MetricPeriod.values()) {
            assertEquals(period.startOf(WEDNESDAY), period.minusWindows(WEDNESDAY, 0), period.name());
        }
    }

    @Test
    @DisplayName("every window start is a fixed point, and every step lands on one")
    void windowStartsAreStable() {
        // The property the whole table depends on: rolling the same window up twice has to
        // produce the same period_start, or the unique constraint stops collapsing the two
        // and the history grows a duplicate every night.
        for (MetricPeriod period : MetricPeriod.values()) {
            LocalDate start = period.startOf(WEDNESDAY);
            assertEquals(start, period.startOf(start), period + " startOf should be idempotent");

            LocalDate earlier = period.minusWindows(WEDNESDAY, 4);
            assertEquals(earlier, period.startOf(earlier), period + " minusWindows should land on a start");
            assertTrue(earlier.isBefore(start), period + " minusWindows should go backwards");
        }
    }
}
