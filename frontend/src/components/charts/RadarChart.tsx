import { useState } from 'react';

import { SERIES_CAP, chartColor } from '../../lib/scores';
import { ChartFrame } from './ChartFrame';
import type { ChartTable, LegendItem } from './ChartFrame';
import { ChartTooltip } from './ChartTooltip';
import type { TooltipRow } from './ChartTooltip';
import { CHROME, MARK, clamp, formatTick, polar, polygonPath } from './geometry';
import type { Maybe } from './geometry';
import { useSize } from './useSize';

/**
 * A profile across a fixed set of dimensions.
 *
 * The one form here where two marks can end up touching anywhere, not just as
 * neighbours, so it is capped at three overlaid series - `SERIES_CAP.overlapping`. The
 * palette's separation guarantee covers the first three slots against each other and
 * only neighbours after that; a fourth overlay would be two colours nobody checked
 * sitting on top of one another.
 *
 * Every axis shares one scale, which is what makes the shape mean anything. A radar with
 * per-axis scales is a dual-axis chart with more axes.
 */

export interface RadarSeries {
  key: string;
  label: string;
  /** One value per axis, in the same order. */
  values: readonly Maybe[];
  color?: string;
}

export function RadarChart({
  axes,
  series,
  size = 260,
  min = 0,
  max = 100,
  valueFormat = formatTick,
  dimensionTitle = 'Dimension',
  label,
  stale = false,
  emptyMessage,
}: {
  /** Axis labels, clockwise from the top. Three at minimum - two axes are a bar chart. */
  axes: readonly string[];
  series: readonly RadarSeries[];
  /** The ring's preferred diameter. Shrunk to fit a narrow card, never grown. */
  size?: number;
  min?: number;
  max?: number;
  valueFormat?: (value: number) => string;
  dimensionTitle?: string;
  label: string;
  stale?: boolean;
  emptyMessage?: string;
}) {
  const [ref, width] = useSize();
  const [active, setActive] = useState<number | null>(null);

  const shown = series.slice(0, SERIES_CAP.overlapping);
  const dropped = series.length - shown.length;

  // 72px each side for the axis labels. "Maintainability" is 15 characters and it has to
  // fit somewhere; the alternative is truncating the name of the thing being measured.
  const radius = Math.max(48, Math.min(size / 2, width > 0 ? width / 2 - 72 : size / 2));
  const height = radius * 2 + 56;
  const cx = width > 0 ? width / 2 : radius + 72;
  const cy = height / 2;

  const count = axes.length;
  const span = max - min || 1;
  const toRadius = (value: number) => (clamp(value, min, max) - min) * (radius / span);
  const at = (index: number, value: number) => polar(cx, cy, toRadius(value), (index * 360) / count);
  const vertex = (index: number, factor: number) => polar(cx, cy, radius * factor, (index * 360) / count);

  const hasData =
    count >= 3 &&
    shown.some((line) => line.values.some((value) => typeof value === 'number' && Number.isFinite(value)));

  const legend: LegendItem[] = shown.map((line, index) => ({
    label: line.label,
    color: line.color ?? chartColor(index),
    shape: 'line',
  }));

  const table: ChartTable = {
    columns: [dimensionTitle, ...shown.map((line) => line.label)],
    rows: axes.map((axisLabel, index) => [
      axisLabel,
      ...shown.map((line) => {
        const value = line.values[index];
        return typeof value === 'number' && Number.isFinite(value) ? valueFormat(value) : '—';
      }),
    ]),
  };

  const move = (index: number | null) => setActive(index == null ? null : clamp(index, 0, Math.max(0, count - 1)));

  const activeRows: TooltipRow[] =
    active == null
      ? []
      : shown.map((line, index) => {
          const value = line.values[active];
          const present = typeof value === 'number' && Number.isFinite(value);
          return {
            label: line.label,
            value: present ? valueFormat(value) : '—',
            color: line.color ?? chartColor(index),
            shape: 'line' as const,
          };
        });

  const rings = [0.25, 0.5, 0.75, 1];

  return (
    <ChartFrame
      label={label}
      legend={legend}
      table={table}
      stale={stale}
      empty={!hasData}
      emptyMessage={emptyMessage}
      height={height}
      note={
        dropped > 0 ? (
          // Said out loud rather than dropped quietly. A chart that silently shows three
          // of five series is a chart that reads as complete and is not.
          <span className="text-xs text-ink-3">{dropped} more not shown</span>
        ) : null
      }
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
                if (event.key === 'ArrowRight' || event.key === 'ArrowDown') move((active ?? -1) + 1);
                else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') move((active ?? count) - 1);
                else if (event.key === 'Home') move(0);
                else if (event.key === 'End') move(count - 1);
                else if (event.key === 'Escape') move(null);
                else return;
                event.preventDefault();
              }}
            >
              {/* Rings as polygons, not circles: the grid should be the shape the data
                  will be drawn in, so a reader can see how far out a vertex sits. */}
              {rings.map((factor) => (
                <path
                  key={factor}
                  d={polygonPath(axes.map((_, index) => vertex(index, factor)))}
                  fill="none"
                  stroke={factor === 1 ? 'var(--color-line-strong)' : 'var(--color-line)'}
                  strokeWidth={1}
                />
              ))}

              {axes.map((axisLabel, index) => {
                const tip = vertex(index, 1);
                return (
                  <line
                    key={axisLabel}
                    x1={cx}
                    y1={cy}
                    x2={tip.x}
                    y2={tip.y}
                    stroke={active === index ? 'var(--color-line-strong)' : 'var(--color-line)'}
                    strokeWidth={1}
                  />
                );
              })}

              {/* Two ring labels, on the upward spoke. Every ring labelled would print
                  four numbers through the middle of the data. */}
              {[0.5, 1].map((factor) => (
                <text
                  key={factor}
                  x={cx + 5}
                  y={cy - radius * factor}
                  dominantBaseline="middle"
                  fontSize={10}
                  fill="var(--color-ink-3)"
                  className="tabular-nums"
                >
                  {valueFormat(min + span * factor)}
                </text>
              ))}

              {shown.map((line, seriesIndex) => {
                const colour = line.color ?? chartColor(seriesIndex);
                const present = axes.map((_, index) => {
                  const value = line.values[index];
                  return typeof value === 'number' && Number.isFinite(value) ? value : null;
                });
                // A polygon needs every vertex. One missing dimension and the shape
                // closes across the gap, inventing a profile - so an incomplete series
                // is drawn as the points it actually has and nothing more.
                const outline = present.every((value) => value !== null)
                  ? present.map((value, index) => at(index, value ?? min))
                  : null;
                const points = present.map((value, index) => (value == null ? null : at(index, value)));

                return (
                  <g key={line.key}>
                    {outline ? (
                      <>
                        <path d={polygonPath(outline)} fill={colour} opacity={MARK.area} />
                        <path
                          d={polygonPath(outline)}
                          fill="none"
                          stroke={colour}
                          strokeWidth={MARK.stroke}
                          strokeLinejoin="round"
                        />
                      </>
                    ) : null}
                    {points.map((point, index) =>
                      point ? (
                        <circle
                          key={`${line.key}-${index}`}
                          cx={point.x}
                          cy={point.y}
                          r={active === index ? MARK.dotRinged : MARK.dot}
                          fill={colour}
                          // The surface ring is what keeps two overlapping vertices
                          // legible as two marks rather than one muddy blob.
                          stroke="var(--color-surface)"
                          strokeWidth={MARK.ring}
                        />
                      ) : null,
                    )}
                  </g>
                );
              })}

              {/* Labels outside the ring, anchored by which side of the circle they are
                  on, so nothing overlaps the plot. In ink, never in a series colour. */}
              {axes.map((axisLabel, index) => {
                const point = polar(cx, cy, radius + 16, (index * 360) / count);
                const dx = point.x - cx;
                return (
                  <text
                    key={axisLabel}
                    x={point.x}
                    y={point.y}
                    textAnchor={Math.abs(dx) < 6 ? 'middle' : dx > 0 ? 'start' : 'end'}
                    dominantBaseline="middle"
                    fontSize={CHROME.labelSize}
                    fill={active === index ? 'var(--color-ink)' : 'var(--color-ink-2)'}
                  >
                    {axisLabel}
                  </text>
                );
              })}

              {/* One wedge per axis, from the centre out - the region for which this axis
                  is the nearest one. Far bigger than the vertices it selects, which is
                  the point: a 10px dot is not a hit target. */}
              {axes.map((axisLabel, index) => {
                const half = 180 / count;
                const angle = (index * 360) / count;
                const a = polar(cx, cy, radius + 24, angle - half);
                const b = polar(cx, cy, radius + 24, angle + half);
                return (
                  <path
                    key={`hit-${axisLabel}`}
                    d={`M${cx},${cy}L${a.x},${a.y}L${b.x},${b.y}Z`}
                    fill="none"
                    pointerEvents="all"
                    onPointerEnter={() => move(index)}
                    aria-hidden="true"
                  />
                );
              })}
            </svg>

            {active != null ? (
              <ChartTooltip
                x={vertex(active, 1).x}
                y={vertex(active, 1).y}
                bounds={{ width, height }}
                title={axes[active]}
                rows={activeRows}
              />
            ) : null}

            <div className="sr-only" aria-live="polite">
              {active != null
                ? `${axes[active]}: ${shown
                    .map((line) => {
                      const value = line.values[active];
                      const text = typeof value === 'number' && Number.isFinite(value) ? valueFormat(value) : 'no data';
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
