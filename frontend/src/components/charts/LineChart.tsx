import { useState } from 'react';

import { chartColor } from '../../lib/scores';
import { ChartFrame } from './ChartFrame';
import type { ChartTable, LegendItem } from './ChartFrame';
import { ChartTooltip } from './ChartTooltip';
import type { TooltipRow } from './ChartTooltip';
import {
  CHROME,
  MARK,
  areaPath,
  clamp,
  formatTick,
  isolatedPoints,
  labelStride,
  linePath,
  nearestIndex,
  niceAxis,
  pointPositions,
} from './geometry';
import type { Maybe } from './geometry';
import { useSize } from './useSize';

/**
 * Change over time, as lines.
 *
 * One y-axis, always. Two measures on two scales in one frame is the single most
 * common way a chart misleads - the crossover point is an artefact of the two scales
 * the reader cannot see - so a second measure gets a second chart.
 *
 * Missing values break the line rather than bridging it. The backend omits a day with
 * no analysis entirely, and joining across it would draw a trend through a number
 * nobody recorded.
 */

export interface LineSeries {
  key: string;
  label: string;
  /** One value per label, `null` where there is genuinely no measurement. */
  values: readonly Maybe[];
  /** Overrides the palette slot. For a series whose colour means something - a score, a verdict. */
  color?: string;
}

export function LineChart({
  labels,
  series,
  height = 240,
  area = false,
  min,
  max,
  integral = false,
  includeZero = true,
  valueFormat = formatTick,
  xTitle = 'Period',
  valueTitle,
  label,
  stale = false,
  emptyMessage,
}: {
  /** The x-axis categories, already formatted - dates, weeks, versions. */
  labels: readonly string[];
  series: readonly LineSeries[];
  height?: number;
  /**
   * Fills under the line. Honoured for a single series only: two translucent washes
   * stacked produce a third colour that is in no legend.
   */
  area?: boolean;
  min?: number;
  max?: number;
  integral?: boolean;
  includeZero?: boolean;
  valueFormat?: (value: number) => string;
  xTitle?: string;
  /** Names the measure in the table's header. Defaults to the series label. */
  valueTitle?: string;
  label: string;
  stale?: boolean;
  emptyMessage?: string;
}) {
  const [ref, width] = useSize();
  const [active, setActive] = useState<number | null>(null);

  const all = series.flatMap((line) => line.values);
  const axis = niceAxis(all, { min, max, integral, includeZero });
  const hasData = labels.length > 0 && all.some((value) => typeof value === 'number' && Number.isFinite(value));

  // The left gutter is the widest tick label plus room to breathe, not a constant: an
  // axis reading 0-100 and one reading 0-24,000 need different amounts of space, and a
  // constant is either too tight for one or wasteful for the other.
  const tickLabels = axis.ticks.map(valueFormat);
  const gutter = Math.max(
    CHROME.valueGutter,
    Math.max(...tickLabels.map((text) => text.length)) * 6.4 + 10,
  );

  /**
   * End labels, when there is room for them.
   *
   * Two or more series get a legend unconditionally; four or fewer also get their name
   * at the end of their own line, so identity does not depend on matching a swatch to a
   * colour. Below 380px there is no room, and a legend on its own is the honest fallback.
   */
  const wantsEndLabels = series.length >= 2 && series.length <= 4 && width >= 380;
  const endGutter = wantsEndLabels
    ? Math.min(104, Math.max(...series.map((line) => line.label.length)) * 6.2 + 12)
    : 0;

  const plotLeft = gutter;
  const plotRight = Math.max(plotLeft + 1, width - CHROME.padRight - endGutter);
  const plotTop = CHROME.padTop;
  const plotBottom = Math.max(plotTop + 1, height - CHROME.axisBand);

  const xs = pointPositions(labels.length, plotLeft, plotRight);
  const toY = (value: number) =>
    plotBottom - ((value - axis.min) / (axis.max - axis.min || 1)) * (plotBottom - plotTop);

  const stride = labelStride(labels.length, plotRight - plotLeft);
  const legend: LegendItem[] = series.map((line, index) => ({
    label: line.label,
    color: line.color ?? chartColor(index),
    shape: 'line',
  }));

  const table: ChartTable = {
    columns: [xTitle, ...series.map((line) => (series.length === 1 ? (valueTitle ?? line.label) : line.label))],
    rows: labels.map((text, index) => [
      text,
      ...series.map((line) => {
        const value = line.values[index];
        return typeof value === 'number' && Number.isFinite(value) ? valueFormat(value) : '—';
      }),
    ]),
  };

  const move = (index: number | null) =>
    setActive(index == null ? null : clamp(index, 0, Math.max(0, labels.length - 1)));

  /**
   * Every series at the cursor's x, in one card, ordered as the lines are.
   *
   * Descending by value rather than by series order: the reader is matching rows to
   * lines they can see, and alphabetical order would put the bottom line at the top of
   * the tooltip. A series with no value at this x stays in the list as an em dash, so
   * the card does not change height as the cursor moves across a gap.
   */
  const activeRows: TooltipRow[] = (() => {
    if (active == null) {
      return [];
    }
    const entries = series.map((line, index) => {
      const value = line.values[active];
      const present = typeof value === 'number' && Number.isFinite(value);
      return {
        order: present ? value : -Infinity,
        row: {
          label: line.label,
          value: present ? valueFormat(value) : '—',
          color: line.color ?? chartColor(index),
          shape: 'line' as const,
        },
      };
    });
    entries.sort((a, b) => b.order - a.order);
    return entries.map((entry) => entry.row);
  })();

  // The emphasised gridline is zero when zero is on the axis, and the bottom of the
  // plot otherwise. Emphasising both would put a heavy line in two places.
  const baseline = axis.ticks.includes(0) ? 0 : axis.ticks[0];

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
              onPointerMove={(event) => {
                const box = event.currentTarget.getBoundingClientRect();
                move(nearestIndex(event.clientX - box.left, xs));
              }}
              onPointerLeave={() => move(null)}
              onBlur={() => move(null)}
              onKeyDown={(event) => {
                const last = labels.length - 1;
                if (event.key === 'ArrowRight') move((active ?? -1) + 1);
                else if (event.key === 'ArrowLeft') move((active ?? last + 1) - 1);
                else if (event.key === 'Home') move(0);
                else if (event.key === 'End') move(last);
                else if (event.key === 'Escape') move(null);
                else return;
                event.preventDefault();
              }}
            >
              {/* The hit surface, covering the whole frame rather than the marks.
                  `fill="none"` with `pointer-events: all` is the unambiguous way to say
                  "invisible but hittable" - a transparent fill leaves it to the
                  browser's reading of `visiblePainted`. */}
              <rect
                x={0}
                y={0}
                width={width}
                height={height}
                fill="none"
                pointerEvents="all"
                aria-hidden="true"
              />

              {/* Grid: solid hairlines one step off the surface. Dashed gridlines add a
                  texture that competes with the data for no information. */}
              {axis.ticks.map((tick) => (
                <line
                  key={tick}
                  x1={plotLeft}
                  x2={plotRight}
                  y1={toY(tick)}
                  y2={toY(tick)}
                  stroke={tick === baseline ? 'var(--color-line-strong)' : 'var(--color-line)'}
                  strokeWidth={1}
                  shapeRendering="crispEdges"
                />
              ))}

              {axis.ticks.map((tick, index) => (
                <text
                  key={tick}
                  x={plotLeft - 8}
                  y={toY(tick)}
                  textAnchor="end"
                  dominantBaseline="middle"
                  fontSize={CHROME.tickSize}
                  fill="var(--color-ink-3)"
                  className="tabular-nums"
                >
                  {tickLabels[index]}
                </text>
              ))}

              {labels.map((text, index) =>
                index % stride === 0 || index === labels.length - 1 ? (
                  <text
                    key={`${text}-${index}`}
                    x={xs[index]}
                    y={plotBottom + 15}
                    textAnchor={index === 0 ? 'start' : index === labels.length - 1 ? 'end' : 'middle'}
                    fontSize={CHROME.labelSize}
                    fill="var(--color-ink-3)"
                  >
                    {text}
                  </text>
                ) : null,
              )}

              {/* The crosshair sits under the lines, so it never crosses a mark. */}
              {active != null && xs[active] != null ? (
                <line
                  x1={xs[active]}
                  x2={xs[active]}
                  y1={plotTop}
                  y2={plotBottom}
                  stroke="var(--color-line-strong)"
                  strokeWidth={1}
                  shapeRendering="crispEdges"
                />
              ) : null}

              {series.map((line, index) => {
                const colour = line.color ?? chartColor(index);
                const points = labels.map((_, position) => {
                  const value = line.values[position];
                  return {
                    x: xs[position] ?? plotLeft,
                    y: typeof value === 'number' && Number.isFinite(value) ? toY(value) : null,
                  };
                });

                return (
                  <g key={line.key}>
                    {area && series.length === 1 ? (
                      <path d={areaPath(points, plotBottom)} fill={colour} opacity={MARK.area} />
                    ) : null}
                    <path
                      d={linePath(points)}
                      fill="none"
                      stroke={colour}
                      strokeWidth={MARK.stroke}
                      strokeLinecap="round"
                      strokeLinejoin="round"
                    />
                    {/* A day surrounded by two missing days has no line to belong to, so
                        it is drawn as a dot. Otherwise it is data that does not appear. */}
                    {isolatedPoints(points).map((point) => (
                      <circle key={point.x} cx={point.x} cy={point.y} r={MARK.dot} fill={colour} />
                    ))}
                  </g>
                );
              })}

              {/* Direct labels last, so nothing draws over them. In ink, never in the
                  series colour: text at 11px in a chart hue is the contrast case that
                  fails, and the line beside it already carries the identity. */}
              {wantsEndLabels
                ? endLabelLayout(series, labels.length, toY, plotTop, plotBottom).map((item) => (
                    <text
                      key={item.key}
                      x={plotRight + 8}
                      y={item.y}
                      dominantBaseline="middle"
                      fontSize={CHROME.labelSize}
                      fill="var(--color-ink-2)"
                    >
                      {item.label}
                    </text>
                  ))
                : null}

              {active != null
                ? series.map((line, index) => {
                    const value = line.values[active];
                    if (typeof value !== 'number' || !Number.isFinite(value)) {
                      return null;
                    }
                    return (
                      <circle
                        key={line.key}
                        cx={xs[active]}
                        cy={toY(value)}
                        r={MARK.dotRinged}
                        fill={line.color ?? chartColor(index)}
                        // A surface ring, not a border: it separates the dot from
                        // whatever it is sitting on without adding an outline to the mark.
                        stroke="var(--color-surface)"
                        strokeWidth={MARK.ring}
                      />
                    );
                  })
                : null}
            </svg>

            {active != null && xs[active] != null ? (
              <ChartTooltip
                x={xs[active]!}
                y={clamp(
                  Math.min(
                    ...series.map((line) => {
                      const value = line.values[active];
                      return typeof value === 'number' && Number.isFinite(value) ? toY(value) : Infinity;
                    }),
                  ),
                  plotTop,
                  plotBottom,
                )}
                bounds={{ width, height }}
                title={labels[active]}
                rows={activeRows}
              />
            ) : null}

            {/* What the keyboard reader hears as the cursor moves. The chart is one tab
                stop; arrow keys walk it, and this says where they landed. */}
            <div className="sr-only" aria-live="polite">
              {active != null
                ? `${labels[active]}: ${series
                    .map((line) => {
                      const value = line.values[active];
                      const text =
                        typeof value === 'number' && Number.isFinite(value) ? valueFormat(value) : 'no data';
                      return `${line.label} ${text}`;
                    })
                    .join(', ')}`
                : ''}
            </div>
          </>
        ) : null}
      </div>
    </ChartFrame>
  );
}

/**
 * End labels, pushed apart until they stop overlapping.
 *
 * Two lines that finish a point apart would otherwise print their names on top of each
 * other, which is worse than no direct label at all. A single pass down and, if that
 * runs off the bottom, one back up: with four labels at most, that always converges.
 */
function endLabelLayout(
  series: readonly LineSeries[],
  count: number,
  toY: (value: number) => number,
  top: number,
  bottom: number,
): { key: string; label: string; y: number }[] {
  const gap = 14;
  const placed = series
    .map((line) => {
      for (let index = count - 1; index >= 0; index -= 1) {
        const value = line.values[index];
        if (typeof value === 'number' && Number.isFinite(value)) {
          return { key: line.key, label: line.label, y: toY(value) };
        }
      }
      return null;
    })
    .filter((item): item is { key: string; label: string; y: number } => item !== null)
    .sort((a, b) => a.y - b.y);

  let previous = top - gap;
  for (const item of placed) {
    item.y = Math.max(item.y, previous + gap);
    previous = item.y;
  }

  const overflow = (placed[placed.length - 1]?.y ?? 0) - bottom;
  if (overflow > 0) {
    let next = bottom + gap;
    for (let index = placed.length - 1; index >= 0; index -= 1) {
      placed[index]!.y = Math.min(placed[index]!.y, next - gap);
      next = placed[index]!.y;
    }
  }

  return placed.map((item) => ({ ...item, y: clamp(item.y, top, bottom) }));
}
