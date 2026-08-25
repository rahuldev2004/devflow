import { cn } from '../../lib/cn';
import { MARK, areaPath, linePath, segments } from './geometry';
import type { Maybe } from './geometry';
import { useSize } from './useSize';

/**
 * The trend line inside a stat tile.
 *
 * The one form in the kit with no axes, no legend, no tooltip and no table twin, and
 * all four absences are the same decision: the tile's own number is the value, and the
 * sparkline is only there to say which way it has been going. A hover layer on it would
 * be a second, worse version of the chart on the page below.
 *
 * The scale is the data's own range, not zero-based - the deliberate opposite of every
 * other chart here. An overall score moving 78 → 84 is the whole point of the tile, and
 * a zero baseline renders it as a flat line six pixels off the floor. Nobody reads a
 * magnitude off a 60-pixel-wide line, so there is nothing to exaggerate.
 */
export function Sparkline({
  values,
  color = 'var(--color-chart-1)',
  height = 36,
  area = true,
  label,
  className,
}: {
  values: readonly Maybe[];
  /** The series colour. One hue: a sparkline is always a single series. */
  color?: string;
  height?: number;
  area?: boolean;
  /** What a screen reader hears in place of the line - "Overall score, last 14 days". */
  label: string;
  className?: string;
}) {
  const [ref, width] = useSize();

  // The dot at the end sticks out furthest, so it sets the padding on every side.
  const pad = MARK.stroke / 2 + 3;
  const plotHeight = Math.max(1, height - pad * 2);
  const plotWidth = Math.max(1, width - pad * 2);

  const finite = values.filter((value): value is number => typeof value === 'number' && Number.isFinite(value));
  const low = finite.length ? Math.min(...finite) : 0;
  const high = finite.length ? Math.max(...finite) : 1;
  // A flat series draws through the middle rather than dividing by zero.
  const span = high - low || 1;

  const points = values.map((value, index) => ({
    x: pad + (values.length > 1 ? (plotWidth * index) / (values.length - 1) : plotWidth / 2),
    y:
      typeof value === 'number' && Number.isFinite(value)
        ? pad + plotHeight - ((value - low) / span) * plotHeight
        : null,
  }));

  const runs = segments(points);
  const last = runs[runs.length - 1]?.at(-1);
  const drawable = width > 0 && finite.length >= 2;

  return (
    <div ref={ref} className={cn('w-full', className)} style={{ height }}>
      {drawable ? (
        <svg width={width} height={height} role="img" aria-label={label} className="block overflow-visible">
          {area ? <path d={areaPath(points, pad + plotHeight)} fill={color} opacity={MARK.area} /> : null}
          <path
            d={linePath(points)}
            fill="none"
            stroke={color}
            strokeWidth={MARK.stroke}
            strokeLinecap="round"
            strokeLinejoin="round"
          />
          {/* The current period, marked. Small on purpose - it is an emphasis mark, not
              a hit target, so the 8px floor for something clickable does not apply. */}
          {last ? <circle cx={last.x} cy={last.y} r={2.5} fill={color} /> : null}
        </svg>
      ) : null}
    </div>
  );
}
