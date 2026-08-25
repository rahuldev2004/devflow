import { useState } from 'react';

import { truncateMiddle } from '../../lib/format';
import { chartColor } from '../../lib/scores';
import { ChartFrame } from './ChartFrame';
import type { ChartTable, LegendItem } from './ChartFrame';
import { ChartTooltip } from './ChartTooltip';
import type { TooltipRow } from './ChartTooltip';
import { CHROME, MARK, clamp, formatTick, linear, niceAxis, roundedBar } from './geometry';
import { useSize } from './useSize';

/**
 * Comparison across categories, as horizontal bars.
 *
 * Horizontal because the categories here are names - repositories, rule ids, file
 * paths - and a name reads left to right. Rotating thirty labels forty-five degrees to
 * fit them under vertical columns is the alternative, and it is worse.
 *
 * No value axis and no gridlines: each bar carries its number at its tip. That is the
 * order the guidance puts them in - a direct label beats a gridline, and a gridline
 * beats a second axis - and with the number right there, a grid is decoration.
 *
 * Height grows with the row count rather than being fixed. A fixed height with more
 * rows than fit is how the last three categories end up outside the card.
 */

export interface BarSeries {
  key: string;
  label: string;
  /** One value per category. Negative values are not supported - see the module note. */
  values: readonly number[];
  color?: string;
}

export function BarChart({
  categories,
  series,
  stacked = false,
  rowHeight,
  valueFormat = formatTick,
  integral = true,
  categoryTitle = 'Category',
  valueTitle = 'Value',
  label,
  stale = false,
  emptyMessage,
}: {
  categories: readonly string[];
  series: readonly BarSeries[];
  /**
   * Stacks the series into one bar per category instead of placing them side by side.
   * Stacked answers "what is the total, and of what"; grouped answers "which is
   * biggest" - they are different questions and only one of them is on the screen.
   */
  stacked?: boolean;
  /** Overrides the computed row height. The default grows with the series count. */
  rowHeight?: number;
  valueFormat?: (value: number) => string;
  integral?: boolean;
  categoryTitle?: string;
  valueTitle?: string;
  label: string;
  stale?: boolean;
  emptyMessage?: string;
}) {
  const [ref, width] = useSize();
  const [active, setActive] = useState<number | null>(null);

  const count = categories.length;
  const band = rowHeight ?? Math.max(30, 10 + series.length * 15);
  const padY = 4;
  const height = Math.max(band, count * band) + padY * 2;

  const totals = categories.map((_, index) => series.reduce((sum, line) => sum + (line.values[index] ?? 0), 0));
  const peak = stacked
    ? Math.max(0, ...totals)
    : Math.max(0, ...series.flatMap((line) => categories.map((_, index) => line.values[index] ?? 0)));
  const hasData = count > 0 && peak > 0;

  const axis = niceAxis([peak], { min: 0, integral, count: 3 });

  // Left for the names, right for the numbers, and the bars get what is left. The name
  // column is capped at 42% of the frame: past that the bars are too short to compare,
  // which is the only thing they are there for.
  const longestName = Math.max(1, ...categories.map((text) => text.length));
  const nameWidth = clamp(longestName * 6.6 + 8, 64, Math.max(64, width * 0.42));
  const valueWidth = Math.max(...totals.map((total) => valueFormat(total).length), 3) * 6.8 + 12;

  const barLeft = nameWidth;
  const barRight = Math.max(barLeft + 1, width - valueWidth);
  const toX = linear(0, axis.max, barLeft, barRight);
  const nameChars = Math.max(6, Math.floor((nameWidth - 8) / 6.6));

  const legend: LegendItem[] = series.map((line, index) => ({
    label: line.label,
    color: line.color ?? chartColor(index),
    shape: 'rect',
  }));

  const table: ChartTable = {
    columns: [
      categoryTitle,
      ...series.map((line) => (series.length === 1 ? valueTitle : line.label)),
      ...(series.length > 1 ? ['Total'] : []),
    ],
    rows: categories.map((name, index) => [
      name,
      ...series.map((line) => valueFormat(line.values[index] ?? 0)),
      ...(series.length > 1 ? [valueFormat(totals[index] ?? 0)] : []),
    ]),
  };

  const move = (index: number | null) => setActive(index == null ? null : clamp(index, 0, Math.max(0, count - 1)));

  const activeRows: TooltipRow[] =
    active == null
      ? []
      : [
          ...series.map((line, index) => ({
            label: line.label,
            value: valueFormat(line.values[active] ?? 0),
            color: line.color ?? chartColor(index),
            shape: 'rect' as const,
          })),
          ...(series.length > 1 ? [{ label: 'Total', value: valueFormat(totals[active] ?? 0) }] : []),
        ];

  return (
    <ChartFrame
      label={label}
      legend={legend}
      table={table}
      stale={stale}
      empty={!hasData}
      emptyMessage={emptyMessage}
      height={height}
    >
      <div ref={ref} className="relative w-full" style={{ height }}>
        {width > 0 && hasData ? (
          <>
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
                if (event.key === 'ArrowDown') move((active ?? -1) + 1);
                else if (event.key === 'ArrowUp') move((active ?? count) - 1);
                else if (event.key === 'Home') move(0);
                else if (event.key === 'End') move(count - 1);
                else if (event.key === 'Escape') move(null);
                else return;
                event.preventDefault();
              }}
            >
              {categories.map((name, index) => {
                const rowTop = padY + index * band;
                const isActive = active === index;
                const total = totals[index] ?? 0;

                // Thickness is capped rather than derived: a bar thick enough to read as
                // a block of colour has stopped being a measure of anything.
                const thickness = stacked
                  ? Math.min(MARK.bar, band - 10)
                  : Math.min(MARK.bar, (band - 10) / Math.max(1, series.length));
                const groupHeight = stacked ? thickness : thickness * series.length - MARK.gap;
                const stackTop = rowTop + (band - groupHeight) / 2;

                return (
                  <g key={`${name}-${index}`}>
                    {/* The lift. A band behind the whole row, so the hit target and the
                        highlight are the same shape - a bar that highlights only where it
                        is painted means a short bar is nearly unhoverable. */}
                    {isActive ? (
                      <rect
                        x={0}
                        y={rowTop + 1}
                        width={width}
                        height={band - 2}
                        rx={6}
                        fill="var(--color-raised)"
                      />
                    ) : null}

                    <text
                      x={barLeft - 10}
                      y={rowTop + band / 2}
                      textAnchor="end"
                      dominantBaseline="middle"
                      fontSize={CHROME.labelSize + 1}
                      fill={isActive ? 'var(--color-ink)' : 'var(--color-ink-2)'}
                    >
                      {truncateMiddle(name, nameChars)}
                    </text>

                    {stacked
                      ? stackSegments(series, index).map((segment) => (
                          <path
                            key={segment.key}
                            d={roundedBar(
                              toX(segment.from),
                              stackTop,
                              segmentWidth(toX(segment.from), toX(segment.to), segment.last),
                              thickness,
                              segment.last ? 'right' : 'none',
                            )}
                            fill={segment.color}
                          />
                        ))
                      : series.map((line, seriesIndex) => (
                          <path
                            key={line.key}
                            d={roundedBar(
                              barLeft,
                              stackTop + seriesIndex * thickness,
                              Math.max(0, toX(line.values[index] ?? 0) - barLeft),
                              // The 2px gap between grouped bars comes out of the bar,
                              // not out of the row, so the group stays centred.
                              Math.max(1, thickness - MARK.gap),
                              'right',
                            )}
                            fill={line.color ?? chartColor(seriesIndex)}
                          />
                        ))}

                    {/* The value at the tip, in ink. Text never wears the series colour:
                        the bar it sits beside already said which series this is.
                        Grouped bars each get their own, because one number beside three
                        bars does not say which bar it counts. */}
                    {stacked || series.length === 1 ? (
                      <TipValue
                        x={toX(total)}
                        y={rowTop + band / 2}
                        limit={barRight}
                        active={isActive}
                        text={valueFormat(total)}
                      />
                    ) : (
                      series.map((line, seriesIndex) => (
                        <TipValue
                          key={line.key}
                          x={toX(line.values[index] ?? 0)}
                          y={stackTop + seriesIndex * thickness + (thickness - MARK.gap) / 2}
                          limit={barRight}
                          active={isActive}
                          text={valueFormat(line.values[index] ?? 0)}
                        />
                      ))
                    )}

                    {/* The hit surface, last so nothing sits above it. A full row is well
                        past the 24px minimum in both directions. */}
                    <rect
                      x={0}
                      y={rowTop}
                      width={width}
                      height={band}
                      fill="none"
                      pointerEvents="all"
                      onPointerEnter={() => move(index)}
                      aria-hidden="true"
                    />
                  </g>
                );
              })}

              {/* The baseline every bar starts from. One step stronger than a gridline
                  would be, because it is the only reference line here. */}
              <line
                x1={barLeft}
                x2={barLeft}
                y1={padY}
                y2={height - padY}
                stroke="var(--color-line-strong)"
                strokeWidth={1}
                shapeRendering="crispEdges"
              />
            </svg>

            {active != null ? (
              <ChartTooltip
                x={clamp(toX(stacked || series.length === 1 ? (totals[active] ?? 0) : rowPeak(series, active)), barLeft, barRight)}
                y={padY + active * band + band / 2}
                bounds={{ width, height }}
                title={categories[active]}
                rows={activeRows}
              />
            ) : null}

            <div className="sr-only" aria-live="polite">
              {active != null
                ? `${categories[active]}: ${series
                    .map((line) => `${line.label} ${valueFormat(line.values[active] ?? 0)}`)
                    .join(', ')}`
                : ''}
            </div>
          </>
        ) : null}
      </div>
    </ChartFrame>
  );
}

/** Running offsets for one category's stack, with the outermost non-zero segment marked. */
function stackSegments(
  series: readonly BarSeries[],
  index: number,
): { key: string; from: number; to: number; color: string; last: boolean }[] {
  const parts: { key: string; from: number; to: number; color: string; last: boolean }[] = [];
  let cursor = 0;

  series.forEach((line, seriesIndex) => {
    const value = line.values[index] ?? 0;
    if (value <= 0) {
      return;
    }
    parts.push({
      key: line.key,
      from: cursor,
      to: cursor + value,
      color: line.color ?? chartColor(seriesIndex),
      last: false,
    });
    cursor += value;
  });

  const outermost = parts[parts.length - 1];
  if (outermost) {
    outermost.last = true;
  }
  return parts;
}

/**
 * A stack segment's drawn width, with the surface gap taken out of its right edge.
 *
 * Skipped when the segment is barely wider than the gap: a 3px segment minus 2px is a
 * 1px sliver next to a 2px hole, which reads as a rendering fault rather than as a
 * category. Two touching slivers are honest; a missing one is not.
 */
function segmentWidth(from: number, to: number, last: boolean): number {
  const raw = Math.max(0, to - from);
  if (last || raw <= MARK.gap + 2) {
    return raw;
  }
  return raw - MARK.gap;
}

/**
 * A bar's number, just past its tip.
 *
 * Clamped to the plot's right edge, which is why the frame reserves a column for it:
 * the alternative is a label that runs outside the card, and the alternative to *that*
 * is `overflow: hidden`, which silently deletes the number instead of moving it.
 */
function TipValue({
  x,
  y,
  limit,
  active,
  text,
}: {
  x: number;
  y: number;
  limit: number;
  active: boolean;
  text: string;
}) {
  return (
    <text
      x={Math.min(x, limit) + 6}
      y={y}
      dominantBaseline="middle"
      fontSize={CHROME.labelSize + 1}
      fill={active ? 'var(--color-ink)' : 'var(--color-ink-2)'}
      className="tabular-nums"
    >
      {text}
    </text>
  );
}

/** The longest bar in a grouped row - where the tooltip anchors. */
function rowPeak(series: readonly BarSeries[], index: number): number {
  return Math.max(0, ...series.map((line) => line.values[index] ?? 0));
}
