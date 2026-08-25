import { useState } from 'react';

import { chartColor } from '../../lib/scores';
import { ChartFrame } from './ChartFrame';
import type { ChartTable, LegendItem } from './ChartFrame';
import { ChartTooltip } from './ChartTooltip';
import type { TooltipRow } from './ChartTooltip';
import { MARK, annulusPath, clamp, formatTick, polar } from './geometry';
import { useSize } from './useSize';

/**
 * Part of a whole, at a glance.
 *
 * Only when the reader's question is "roughly what share", and only up to six segments.
 * If the question is "which is biggest" or the values are close, a bar chart answers it
 * and this does not - two arcs three percent apart are indistinguishable no matter what
 * colour they are.
 *
 * The hole is not decoration. It holds the total, which is the number a share is a
 * share *of*, and on hover it holds the segment under the cursor - so identity does not
 * depend on a round trip to the legend.
 */

export interface DonutSlice {
  key: string;
  label: string;
  value: number;
  color?: string;
}

export function DonutChart({
  slices,
  size = 200,
  thickness = 22,
  centerLabel = 'Total',
  valueFormat = formatTick,
  label,
  stale = false,
  emptyMessage,
}: {
  slices: readonly DonutSlice[];
  size?: number;
  thickness?: number;
  /** What the number in the hole is. Replaced by the segment's own label on hover. */
  centerLabel?: string;
  valueFormat?: (value: number) => string;
  label: string;
  stale?: boolean;
  emptyMessage?: string;
}) {
  const [ref, width] = useSize();
  const [active, setActive] = useState<number | null>(null);

  // Shrinks to fit a narrow card rather than overflowing it, and never grows past the
  // size asked for - a 400px donut is a decoration, not a reading.
  const box = width > 0 ? Math.min(size, width) : size;
  const centre = box / 2;
  const outer = centre - 2;
  const inner = Math.max(4, outer - thickness);
  const mid = (outer + inner) / 2;

  /**
   * Colours resolved before anything is filtered out.
   *
   * Colour follows the entity, not its position among the survivors. Resolving after the
   * filter would mean a week where SECURITY happens to be zero repaints PERFORMANCE in
   * SECURITY's colour, and the same slice would be two different colours on two days.
   */
  const painted = slices.map((slice, index) => ({ ...slice, paint: slice.color ?? chartColor(index) }));
  const drawn = painted.filter((slice) => Number.isFinite(slice.value) && slice.value > 0);
  const total = drawn.reduce((sum, slice) => sum + slice.value, 0);
  const hasData = total > 0;

  // The gap is 2px of surface measured along the ring, converted to the angle that
  // subtends it. Expressed in degrees it would be right at one radius and wrong at
  // every other.
  const padDeg = (MARK.gap / mid) * (180 / Math.PI);

  const arcs = layout(drawn, total, padDeg);
  const share = (value: number) => `${Math.round((value / (total || 1)) * 100)}%`;

  const legend: LegendItem[] = painted.map((slice) => ({
    label: slice.label,
    color: slice.paint,
    shape: 'rect',
    muted: !(Number.isFinite(slice.value) && slice.value > 0),
  }));

  const table: ChartTable = {
    columns: ['Segment', 'Value', 'Share'],
    rows: slices.map((slice) => [slice.label, valueFormat(slice.value), share(slice.value)]),
  };

  const move = (index: number | null) =>
    setActive(index == null ? null : clamp(index, 0, Math.max(0, arcs.length - 1)));

  const current = active == null ? null : arcs[active];
  const activeRows: TooltipRow[] = current
    ? [
        { label: current.slice.label, value: valueFormat(current.slice.value), color: current.color, shape: 'rect' },
        { label: `of ${valueFormat(total)}`, value: share(current.slice.value) },
      ]
    : [];

  return (
    <ChartFrame
      label={label}
      legend={legend}
      table={table}
      stale={stale}
      empty={!hasData}
      emptyMessage={emptyMessage}
      height={size}
    >
      <div ref={ref} className="relative flex w-full justify-center">
        {hasData ? (
          <div className="relative" style={{ width: box, height: box }}>
            <svg
              width={box}
              height={box}
              role="img"
              aria-label={label}
              tabIndex={0}
              className="block"
              onPointerLeave={() => move(null)}
              onBlur={() => move(null)}
              onKeyDown={(event) => {
                if (event.key === 'ArrowRight' || event.key === 'ArrowDown') move((active ?? -1) + 1);
                else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') move((active ?? arcs.length) - 1);
                else if (event.key === 'Home') move(0);
                else if (event.key === 'End') move(arcs.length - 1);
                else if (event.key === 'Escape') move(null);
                else return;
                event.preventDefault();
              }}
            >
              {/* One segment is a whole ring, and a ring has no ends to leave a gap
                  between. Drawing it as an arc produces a hairline seam at twelve
                  o'clock that looks like a defect in the data. */}
              {arcs.length === 1 ? (
                <circle
                  cx={centre}
                  cy={centre}
                  r={mid}
                  fill="none"
                  stroke={arcs[0]!.color}
                  strokeWidth={outer - inner}
                />
              ) : (
                arcs.map((arc, index) => (
                  <path
                    key={arc.slice.key}
                    d={annulusPath(centre, centre, outer, inner, arc.from, arc.to)}
                    fill={arc.color}
                    // Dimming the rest, rather than growing the one under the cursor:
                    // a segment that changes radius on hover changes the shape the
                    // reader is comparing, mid-comparison.
                    opacity={active == null || active === index ? 1 : 0.4}
                    className="transition-opacity duration-150"
                  />
                ))
              )}

              {/* Hit targets, wider than the ring on both sides. The ring itself is 22px
                  and the floor for something pointable is 24px, so the target is its own
                  shape rather than the mark's. */}
              {arcs.map((arc, index) => (
                <path
                  key={`hit-${arc.slice.key}`}
                  d={annulusPath(
                    centre,
                    centre,
                    outer + 2,
                    Math.max(2, inner - 8),
                    arc.trueFrom,
                    arc.trueTo,
                  )}
                  fill="none"
                  pointerEvents="all"
                  onPointerEnter={() => move(index)}
                  aria-hidden="true"
                />
              ))}
            </svg>

            {/* The hole. Proportional figures, not tabular: a lone large number wants
                even spacing, and tabular digits leave a gap after every 1. */}
            <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center px-6 text-center">
              <span className="text-2xl leading-none font-semibold text-ink">
                {current ? valueFormat(current.slice.value) : valueFormat(total)}
              </span>
              <span className="mt-1 max-w-full truncate text-xs text-ink-3">
                {current ? current.slice.label : centerLabel}
              </span>
            </div>

            {current ? (
              <ChartTooltip
                x={polar(centre, centre, mid, (current.trueFrom + current.trueTo) / 2).x}
                y={polar(centre, centre, mid, (current.trueFrom + current.trueTo) / 2).y}
                bounds={{ width: box, height: box }}
                rows={activeRows}
              />
            ) : null}

            <div className="sr-only" aria-live="polite">
              {current
                ? `${current.slice.label}: ${valueFormat(current.slice.value)}, ${share(current.slice.value)} of ${valueFormat(total)}`
                : ''}
            </div>
          </div>
        ) : null}
      </div>
    </ChartFrame>
  );
}

interface PaintedSlice extends DonutSlice {
  paint: string;
}

interface Arc {
  slice: PaintedSlice;
  color: string;
  /** Drawn edges, with the surface gap taken out. */
  from: number;
  to: number;
  /** True edges, for the hit target and the tooltip's anchor - the gap is not a dead zone. */
  trueFrom: number;
  trueTo: number;
}

/**
 * Segment angles, clockwise from twelve o'clock.
 *
 * The gap comes out of each segment's trailing edge, and is skipped for a segment too
 * small to give it up - taking 1.3 degrees from a 1-degree slice inverts it, and an
 * inverted arc draws as a shape that is not in the data at all.
 */
function layout(slices: readonly PaintedSlice[], total: number, padDeg: number): Arc[] {
  let cursor = 0;

  return slices.map((slice) => {
    const sweep = (slice.value / (total || 1)) * 360;
    const from = cursor;
    const to = cursor + sweep;
    cursor = to;

    return {
      slice,
      color: slice.paint,
      from,
      to: sweep > padDeg * 2 ? to - padDeg : to,
      trueFrom: from,
      trueTo: to,
    };
  });
}
