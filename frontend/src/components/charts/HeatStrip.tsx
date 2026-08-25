import { useState } from 'react';

import { formatDate, pluralize } from '../../lib/format';
import { HEAT_COLORS, heatColor } from '../../lib/scores';
import { ChartFrame } from './ChartFrame';
import type { ChartTable } from './ChartFrame';
import { ChartTooltip } from './ChartTooltip';
import { clamp } from './geometry';

/**
 * Activity per day, as a calendar.
 *
 * A magnitude, so one hue in five steps rather than five hues - and on a dark surface
 * the ramp runs dark to light, because "more" has to mean "brighter" here. Zero is not
 * the bottom of the ramp: a day with no analysis and a day with one are different facts,
 * so an empty day is drawn in the grid colour and is off the scale entirely.
 *
 * This is the one form in the kit that cannot reach a 24px hit target - a year of 24px
 * cells is a metre and a half wide. The cell is enlarged to its full pitch and the load
 * is carried by the other two paths: arrow keys walk the grid from a single tab stop,
 * and the table view lists every day with its count.
 */

export interface HeatDay {
  /** An ISO date - `2026-08-22`. Parsed as UTC, which is how the backend's `LocalDate` serialises. */
  date: string;
  value: number;
}

const WEEKDAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

export function HeatStrip({
  days,
  cell = 12,
  gap = 3,
  unit = 'analysis',
  unitPlural,
  label,
  stale = false,
  emptyMessage,
}: {
  /** A contiguous run of days, oldest first. Gaps in the run are drawn as empty days. */
  days: readonly HeatDay[];
  cell?: number;
  gap?: number;
  /** What one of the things is - "analysis", "commit", "finding". Singular. */
  unit?: string;
  /** The plural, where adding an s is wrong. "analysis" needs this; "commit" does not. */
  unitPlural?: string;
  label: string;
  stale?: boolean;
  emptyMessage?: string;
}) {
  const [active, setActive] = useState<number | null>(null);

  const pitch = cell + gap;
  const gutter = 30;
  const monthBand = 16;
  const plural = unitPlural ?? `${unit}s`;

  const grid = layout(days);
  const columns = Math.max(1, Math.ceil(grid.length / 7));
  const width = gutter + columns * pitch;
  const height = monthBand + 7 * pitch;

  const max = Math.max(0, ...days.map((day) => day.value));
  const hasData = max > 0;

  const table: ChartTable = {
    columns: ['Date', plural.charAt(0).toUpperCase() + plural.slice(1)],
    rows: days.map((day) => [formatDate(day.date), String(day.value)]),
  };

  // Positions are indexed against `grid`, which is padded to start on a Sunday; the
  // cursor moves over `days`, which is not. This maps one to the other.
  const offset = grid.findIndex((entry) => entry !== null);
  const move = (index: number | null) =>
    setActive(index == null ? null : clamp(index, 0, Math.max(0, days.length - 1)));

  const current = active == null ? null : days[active];
  const currentSlot = active == null ? -1 : active + Math.max(0, offset);

  return (
    <ChartFrame
      label={label}
      table={table}
      stale={stale}
      empty={!hasData}
      emptyMessage={emptyMessage}
      height={height}
      note={<RampKey />}
    >
      <div className="relative overflow-x-auto pb-1">
        {hasData ? (
          <div className="relative" style={{ width, height }}>
            <svg
              width={width}
              height={height}
              role="img"
              aria-label={label}
              tabIndex={0}
              className="block"
              onPointerLeave={() => move(null)}
              onBlur={() => move(null)}
              onKeyDown={(event) => {
                if (event.key === 'ArrowRight') move((active ?? -1) + 1);
                else if (event.key === 'ArrowLeft') move((active ?? days.length) - 1);
                else if (event.key === 'ArrowDown') move((active ?? -7) + 7);
                else if (event.key === 'ArrowUp') move((active ?? days.length + 6) - 7);
                else if (event.key === 'Home') move(0);
                else if (event.key === 'End') move(days.length - 1);
                else if (event.key === 'Escape') move(null);
                else return;
                event.preventDefault();
              }}
            >
              {monthColumns(grid).map((month) => (
                <text
                  key={`${month.label}-${month.column}`}
                  x={gutter + month.column * pitch}
                  y={monthBand - 6}
                  fontSize={10}
                  fill="var(--color-ink-3)"
                >
                  {month.label}
                </text>
              ))}

              {/* Three weekday labels, not seven. Seven 10px words stacked in 105px is a
                  block of text beside the data rather than a scale for it. */}
              {[1, 3, 5].map((row) => (
                <text
                  key={row}
                  x={gutter - 8}
                  y={monthBand + row * pitch + cell / 2}
                  textAnchor="end"
                  dominantBaseline="middle"
                  fontSize={10}
                  fill="var(--color-ink-3)"
                >
                  {WEEKDAYS[row]}
                </text>
              ))}

              {grid.map((entry, slot) => {
                const column = Math.floor(slot / 7);
                const row = slot % 7;
                const x = gutter + column * pitch;
                const y = monthBand + row * pitch;
                if (entry === null) {
                  return null;
                }

                const fill = heatColor(entry.day.value, max) ?? 'var(--color-line)';
                const selected = slot === currentSlot;

                return (
                  <g key={entry.day.date}>
                    <rect x={x} y={y} width={cell} height={cell} rx={2} fill={fill} />
                    {/* The lift, as a ring rather than a size change: growing the cell
                        pushes its neighbours' apparent position around. */}
                    {selected ? (
                      <rect
                        x={x - 1}
                        y={y - 1}
                        width={cell + 2}
                        height={cell + 2}
                        rx={3}
                        fill="none"
                        stroke="var(--color-ink)"
                        strokeWidth={1.5}
                      />
                    ) : null}
                    <rect
                      x={x - gap / 2}
                      y={y - gap / 2}
                      width={pitch}
                      height={pitch}
                      fill="none"
                      pointerEvents="all"
                      onPointerEnter={() => move(entry.index)}
                      aria-hidden="true"
                    />
                  </g>
                );
              })}
            </svg>

            {current ? (
              <ChartTooltip
                x={gutter + Math.floor(currentSlot / 7) * pitch + cell / 2}
                y={monthBand + (currentSlot % 7) * pitch + cell / 2}
                bounds={{ width, height }}
                title={formatDate(current.date)}
                rows={[
                  {
                    label: pluralize(current.value, unit, plural),
                    value: String(current.value),
                    color: heatColor(current.value, max) ?? 'var(--color-line-strong)',
                    shape: 'rect',
                  },
                ]}
              />
            ) : null}

            <div className="sr-only" aria-live="polite">
              {current ? `${formatDate(current.date)}: ${current.value} ${pluralize(current.value, unit, plural)}` : ''}
            </div>
          </div>
        ) : null}
      </div>
    </ChartFrame>
  );
}

/** The ramp, with its ends named. Five nameless swatches in the legend would say nothing. */
function RampKey() {
  return (
    <span className="flex items-center gap-1.5 text-xs text-ink-3">
      Less
      {HEAT_COLORS.map((colour) => (
        <span key={colour} aria-hidden="true" className="size-2.5 rounded-sm" style={{ backgroundColor: colour }} />
      ))}
      More
    </span>
  );
}

interface Slot {
  day: HeatDay;
  /** Index into the original `days` array, which the cursor and tooltip use. */
  index: number;
}

/**
 * The days, padded so column zero starts on a Sunday.
 *
 * Dates are read in UTC. A bare `2026-08-22` is UTC midnight, and reading its weekday
 * locally would put a day in the wrong column for every reader west of Greenwich - the
 * whole calendar would shear by one row.
 */
function layout(days: readonly HeatDay[]): (Slot | null)[] {
  const first = days[0];
  if (!first) {
    return [];
  }
  const start = new Date(first.date);
  const pad = Number.isNaN(start.getTime()) ? 0 : start.getUTCDay();

  return [...Array.from({ length: pad }, () => null), ...days.map((day, index) => ({ day, index }))];
}

/** Which column each month starts in, for the labels along the top. */
function monthColumns(grid: readonly (Slot | null)[]): { label: string; column: number }[] {
  const out: { label: string; column: number }[] = [];
  let previous = -1;

  for (let slot = 0; slot < grid.length; slot += 1) {
    const entry = grid[slot];
    if (!entry) {
      continue;
    }
    const date = new Date(entry.day.date);
    if (Number.isNaN(date.getTime())) {
      continue;
    }
    const month = date.getUTCMonth();
    const column = Math.floor(slot / 7);
    // Skipped when the previous label is within two columns: two month names 28px apart
    // overlap, and a February that never appears is better than "FeMar".
    if (month !== previous && (out.length === 0 || column - out[out.length - 1]!.column >= 3)) {
      out.push({ label: MONTHS[month] ?? '', column });
      previous = month;
    } else if (month !== previous) {
      previous = month;
    }
  }

  return out;
}
