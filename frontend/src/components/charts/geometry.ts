import { formatCompactNumber } from '../../lib/format';

/**
 * The arithmetic behind the charts. No React, no colours - numbers in, coordinates out.
 *
 * Everything here works in real pixels rather than a scaled `viewBox`, because the mark
 * specs are in pixels: a 2px line and a 2px surface gap mean 2 device-independent
 * pixels at every container width, and a scaled viewBox would make both of them a
 * function of the breakpoint.
 */

/* --- Mark specs ---------------------------------------------------------- */

/**
 * The measurements every mark in the kit is built from.
 *
 * Named rather than inlined so that "thin marks, 2px gaps" is one decision instead of
 * forty literals that drift apart as charts get added.
 */
export const MARK = {
  /** Line and polygon weight. */
  stroke: 2,
  /** The rounded data-end. Applied to the value end only; the baseline end stays square. */
  radius: 4,
  /** Surface-coloured gap between two fills that would otherwise touch. */
  gap: 2,
  /** Surface-coloured ring around a mark that sits on top of another. */
  ring: 2,
  /** A plain marker's radius: 8px across, which is the floor for something clickable. */
  dot: 4,
  /**
   * A ringed marker's radius. The ring straddles the edge - 1px in, 1px out - so a
   * radius of 5 leaves 8px of actual colour, and the mark is still 8px after the ring
   * eats into it.
   */
  dotRinged: 5,
  /** Maximum bar thickness. Thicker reads as a block of colour rather than a measure. */
  bar: 24,
  /** Minimum hit target, including whatever gap surrounds the mark. */
  hit: 24,
  /** Area fill opacity under a line. Enough to read as a region, not as a mass. */
  area: 0.1,
} as const;

/**
 * Chart chrome. The axis band is part of the height, always.
 *
 * A container tall enough for the plot and not for the labels under it is the most
 * common way an otherwise correct chart ships with its x-axis clipped.
 */
export const CHROME = {
  /** Height reserved below the plot for category or date labels. */
  axisBand: 24,
  /** Width reserved left of the plot for value labels. Widened when the labels are long. */
  valueGutter: 40,
  /** Breathing room above the plot so the top gridline's label is not against the edge. */
  padTop: 12,
  /** Right-hand room so the last point's marker and its ring are not clipped. */
  padRight: 10,
  tickSize: 11,
  labelSize: 11,
} as const;

/* --- Scales -------------------------------------------------------------- */

export type Maybe = number | null | undefined;

/** A linear map from a data domain to a pixel range. Flat domains do not divide by zero. */
export function linear(domainMin: number, domainMax: number, rangeMin: number, rangeMax: number) {
  const span = domainMax - domainMin;
  if (span === 0) {
    const mid = (rangeMin + rangeMax) / 2;
    return () => mid;
  }
  const factor = (rangeMax - rangeMin) / span;
  return (value: number) => rangeMin + (value - domainMin) * factor;
}

/**
 * Evenly spaced band centres across a range - one per category.
 *
 * Centres, not edges: a line's points and a column's middle both want the centre, and
 * computing it from an edge at each call site is how a line ends up half a band off
 * the labels beneath it.
 */
export function bandCentres(count: number, rangeMin: number, rangeMax: number): number[] {
  if (count <= 0) {
    return [];
  }
  if (count === 1) {
    return [(rangeMin + rangeMax) / 2];
  }
  const width = (rangeMax - rangeMin) / count;
  return Array.from({ length: count }, (_, index) => rangeMin + width * (index + 0.5));
}

/**
 * Positions for a line or area, which start and end flush with the plot edges.
 *
 * Different from `bandCentres` on purpose. A column owns a slice of the axis and sits
 * in the middle of it; a line samples an instant, and insetting the first and last
 * samples leaves two unexplained empty strips at the ends of the plot.
 */
export function pointPositions(count: number, rangeMin: number, rangeMax: number): number[] {
  if (count <= 0) {
    return [];
  }
  if (count === 1) {
    return [(rangeMin + rangeMax) / 2];
  }
  const step = (rangeMax - rangeMin) / (count - 1);
  return Array.from({ length: count }, (_, index) => rangeMin + step * index);
}

/* --- Axes ---------------------------------------------------------------- */

const NICE = [1, 2, 2.5, 5, 10];
const NICE_INTEGRAL = [1, 2, 5, 10];

function niceStep(raw: number, ladder: readonly number[]): number {
  if (!Number.isFinite(raw) || raw <= 0) {
    return 1;
  }
  const magnitude = 10 ** Math.floor(Math.log10(raw));
  const normalised = raw / magnitude;
  const chosen = ladder.find((candidate) => normalised <= candidate) ?? 10;
  return chosen * magnitude;
}

export interface Axis {
  min: number;
  max: number;
  ticks: number[];
}

/**
 * A value axis whose ticks land on round numbers.
 *
 * `includeZero` defaults to true, and that is a claim about the data rather than a
 * style: these axes carry counts, scores and durations, and a bar chart whose baseline
 * is 40 rather than 0 exaggerates every difference on it.
 *
 * `integral` keeps the step whole. Without it an axis over 0-3 findings gets ticks at
 * 0.75, and there is no such thing as three quarters of a finding.
 */
export function niceAxis(
  values: readonly Maybe[],
  options: { includeZero?: boolean; min?: number; max?: number; count?: number; integral?: boolean } = {},
): Axis {
  const { includeZero = true, count = 4, integral = false } = options;
  const finite = values.filter((value): value is number => typeof value === 'number' && Number.isFinite(value));

  let low = options.min ?? (finite.length ? Math.min(...finite) : 0);
  let high = options.max ?? (finite.length ? Math.max(...finite) : 1);
  if (includeZero && options.min == null) low = Math.min(0, low);
  if (includeZero && options.max == null) high = Math.max(0, high);

  if (low === high) {
    // A flat series still needs a plot to sit in. Grow upward from the value, so a
    // constant 100 draws along the top rather than through the middle of nowhere.
    high = low === 0 ? 1 : low + Math.abs(low) * 0.25;
  }

  const step = niceStep((high - low) / Math.max(1, count), integral ? NICE_INTEGRAL : NICE);
  const first = Math.floor(low / step) * step;
  const last = Math.ceil(high / step) * step;
  const steps = Math.max(1, Math.round((last - first) / step));
  const decimals = Math.max(0, -Math.floor(Math.log10(step)));

  const ticks = Array.from({ length: steps + 1 }, (_, index) => Number((first + step * index).toFixed(decimals)));
  return { min: ticks[0]!, max: ticks[ticks.length - 1]!, ticks };
}

/** An axis tick as text. Compacted past five figures, where the exact number is not the point. */
export function formatTick(value: number): string {
  if (!Number.isFinite(value)) {
    return '';
  }
  if (Math.abs(value) >= 10_000) {
    return formatCompactNumber(value);
  }
  return Number.isInteger(value) ? String(value) : String(Number(value.toFixed(2)));
}

/**
 * Which of `count` labels to draw, so that they never collide.
 *
 * Every nth, computed from the room each label actually gets. Dropping labels is the
 * right answer here and rotating them is not: a 45-degree date is harder to read than
 * one date in four, and thirty rotated dates are harder still.
 */
export function labelStride(count: number, available: number, labelWidth = 62): number {
  if (count <= 1 || available <= 0) {
    return 1;
  }
  return Math.max(1, Math.ceil(count / Math.max(1, Math.floor(available / labelWidth))));
}

/* --- Paths --------------------------------------------------------------- */

export interface PlotPoint {
  x: number;
  y: number | null;
}

const round = (value: number) => Math.round(value * 100) / 100;

/**
 * Contiguous runs of present values.
 *
 * Missing days are missing, not zero. Bridging the gap draws a line through a value
 * nobody recorded, and a repository with no analysis on the weekend would appear to
 * have coasted smoothly through it.
 */
export function segments(points: readonly PlotPoint[]): { x: number; y: number }[][] {
  const runs: { x: number; y: number }[][] = [];
  let current: { x: number; y: number }[] = [];

  for (const point of points) {
    if (point.y == null || !Number.isFinite(point.y)) {
      if (current.length) runs.push(current);
      current = [];
      continue;
    }
    current.push({ x: point.x, y: point.y });
  }
  if (current.length) runs.push(current);
  return runs;
}

export function linePath(points: readonly PlotPoint[]): string {
  return segments(points)
    .filter((run) => run.length > 1)
    .map((run) => run.map((p, index) => `${index ? 'L' : 'M'}${round(p.x)},${round(p.y)}`).join(''))
    .join(' ');
}

/** The wash under a line. One closed shape per run, so a gap leaves a gap. */
export function areaPath(points: readonly PlotPoint[], baseline: number): string {
  return segments(points)
    .filter((run) => run.length > 1)
    .map((run) => {
      const top = run.map((p, index) => `${index ? 'L' : 'M'}${round(p.x)},${round(p.y)}`).join('');
      return `${top}L${round(run[run.length - 1]!.x)},${round(baseline)}L${round(run[0]!.x)},${round(baseline)}Z`;
    })
    .join(' ');
}

/** Runs of exactly one point, which a line cannot show. The chart dots these itself. */
export function isolatedPoints(points: readonly PlotPoint[]): { x: number; y: number }[] {
  return segments(points)
    .filter((run) => run.length === 1)
    .map((run) => run[0]!);
}

/**
 * A bar with one rounded end.
 *
 * `side` is the value end - `right` for a horizontal bar, `top` for a column, `none`
 * for an inner stack segment. The baseline end stays square deliberately: rounding
 * both ends lifts the bar off its own axis and makes short bars look like pills
 * floating near it.
 */
export function roundedBar(
  x: number,
  y: number,
  width: number,
  height: number,
  side: 'right' | 'top' | 'none',
  radius: number = MARK.radius,
): string {
  const w = Math.max(0, width);
  const h = Math.max(0, height);
  const plain = `M${round(x)},${round(y)}h${round(w)}v${round(h)}h${round(-w)}Z`;
  if (side === 'none' || w <= 0 || h <= 0) {
    return plain;
  }

  if (side === 'right') {
    const r = Math.min(radius, w, h / 2);
    if (r <= 0.5) return plain;
    return (
      `M${round(x)},${round(y)}` +
      `H${round(x + w - r)}A${r},${r} 0 0 1 ${round(x + w)},${round(y + r)}` +
      `V${round(y + h - r)}A${r},${r} 0 0 1 ${round(x + w - r)},${round(y + h)}` +
      `H${round(x)}Z`
    );
  }

  const r = Math.min(radius, h, w / 2);
  if (r <= 0.5) return plain;
  return (
    `M${round(x)},${round(y + h)}` +
    `V${round(y + r)}A${r},${r} 0 0 1 ${round(x + r)},${round(y)}` +
    `H${round(x + w - r)}A${r},${r} 0 0 1 ${round(x + w)},${round(y + r)}` +
    `V${round(y + h)}Z`
  );
}

/* --- Polar --------------------------------------------------------------- */

/** A point on a circle. Zero degrees is twelve o'clock and angles run clockwise. */
export function polar(cx: number, cy: number, radius: number, degrees: number): { x: number; y: number } {
  const radians = ((degrees - 90) * Math.PI) / 180;
  return { x: cx + radius * Math.cos(radians), y: cy + radius * Math.sin(radians) };
}

/**
 * One segment of a ring.
 *
 * Only for partial arcs. A slice covering the whole circle has no start and end to
 * join, and asking for one produces a zero-length path that renders as nothing - a
 * single-value donut is drawn as a stroked `<circle>` instead.
 */
export function annulusPath(
  cx: number,
  cy: number,
  outer: number,
  inner: number,
  startDeg: number,
  endDeg: number,
): string {
  const sweep = endDeg - startDeg;
  if (sweep <= 0) {
    return '';
  }
  const large = sweep > 180 ? 1 : 0;
  const o1 = polar(cx, cy, outer, startDeg);
  const o2 = polar(cx, cy, outer, endDeg);
  const i1 = polar(cx, cy, inner, endDeg);
  const i2 = polar(cx, cy, inner, startDeg);

  return (
    `M${round(o1.x)},${round(o1.y)}` +
    `A${round(outer)},${round(outer)} 0 ${large} 1 ${round(o2.x)},${round(o2.y)}` +
    `L${round(i1.x)},${round(i1.y)}` +
    `A${round(inner)},${round(inner)} 0 ${large} 0 ${round(i2.x)},${round(i2.y)}Z`
  );
}

export function polygonPath(points: readonly { x: number; y: number }[]): string {
  if (points.length < 3) {
    return '';
  }
  return `${points.map((p, index) => `${index ? 'L' : 'M'}${round(p.x)},${round(p.y)}`).join('')}Z`;
}

/* --- Interaction --------------------------------------------------------- */

/** The index whose position is closest to a pointer's x. Used by the crosshair. */
export function nearestIndex(x: number, positions: readonly number[]): number {
  let best = 0;
  let bestDistance = Infinity;
  for (let index = 0; index < positions.length; index += 1) {
    const distance = Math.abs(positions[index]! - x);
    if (distance < bestDistance) {
      bestDistance = distance;
      best = index;
    }
  }
  return best;
}

export function clamp(value: number, low: number, high: number): number {
  return Math.min(high, Math.max(low, value));
}

/** Sums a column across series, for a stacked bar's total and its axis. */
export function columnTotals(rows: readonly (readonly number[])[], length: number): number[] {
  return Array.from({ length }, (_, index) => rows.reduce((sum, row) => sum + (row[index] ?? 0), 0));
}

/** True when every value is absent or zero - the case a chart should refuse to draw. */
export function isEmptyData(values: readonly Maybe[]): boolean {
  return !values.some((value) => typeof value === 'number' && Number.isFinite(value) && value !== 0);
}
