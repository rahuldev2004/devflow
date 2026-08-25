import { useLayoutEffect, useRef, useState } from 'react';

import { cn } from '../../lib/cn';
import { clamp } from './geometry';

/**
 * The hover card.
 *
 * Every label and value that reaches it comes from the API, and React inserts children
 * as text - no `innerHTML` anywhere in this file. A repository called
 * `<img onerror=…>` is a rendering question, not a security incident.
 */

export interface TooltipRow {
  label: string;
  value: string;
  /** The series colour. Absent for a row that is a total or a note rather than a series. */
  color?: string;
  /** How the key is drawn: a stroke for lines, a chip for bars, cells and slices. */
  shape?: 'line' | 'rect';
  /** Draws the row as the emphasised one - the series under the cursor, among several. */
  active?: boolean;
}

/**
 * Positioned in the plot's own pixel space and kept inside it.
 *
 * The size is measured rather than guessed, in a layout effect, so the flip happens
 * before the browser paints. Guessing it is how a six-series tooltip near the right
 * edge ends up half outside the card.
 */
export function ChartTooltip({
  x,
  y,
  bounds,
  title,
  rows,
  footer,
}: {
  x: number;
  y: number;
  bounds: { width: number; height: number };
  title?: string;
  rows: readonly TooltipRow[];
  footer?: string;
}) {
  const ref = useRef<HTMLDivElement | null>(null);
  const [size, setSize] = useState({ width: 0, height: 0 });

  useLayoutEffect(() => {
    const element = ref.current;
    if (element) {
      setSize({ width: element.offsetWidth, height: element.offsetHeight });
    }
  }, [title, rows, footer]);

  const offset = 14;
  const flip = x + offset + size.width > bounds.width;
  const left = clamp(flip ? x - offset - size.width : x + offset, 4, Math.max(4, bounds.width - size.width - 4));
  const top = clamp(y - size.height / 2, 4, Math.max(4, bounds.height - size.height - 4));

  return (
    <div
      ref={ref}
      // Not a hit target. A tooltip that can be hovered is a tooltip that steals the
      // pointer from the mark it describes and then flickers.
      className="animate-fade pointer-events-none absolute z-20 min-w-32 rounded-lg border border-line-strong bg-raised px-3 py-2 shadow-xl shadow-black/40"
      style={{ left, top }}
      role="tooltip"
    >
      {title ? <p className="mb-1.5 text-xs font-medium text-ink-3">{title}</p> : null}
      <ul className="space-y-1">
        {rows.map((row, index) => (
          <li key={`${row.label}-${index}`} className="flex items-center gap-2 text-xs whitespace-nowrap">
            <TooltipKey color={row.color} shape={row.shape} />
            {/* Value first and label second: the number is what the pointer was
                reaching for. `tabular-nums` keeps the column straight across rows. */}
            <span className="font-semibold text-ink tabular-nums">{row.value}</span>
            <span className={cn('truncate', row.active ? 'text-ink' : 'text-ink-2')}>{row.label}</span>
          </li>
        ))}
      </ul>
      {footer ? <p className="mt-1.5 border-t border-line pt-1.5 text-[11px] text-ink-3">{footer}</p> : null}
    </div>
  );
}

/**
 * The series key.
 *
 * A stroke for a line and a chip for a fill, matching the mark it stands for. A box
 * beside a line chart is a small lie about what is on the screen.
 *
 * Each shape spells its own full class list rather than overriding a shared base -
 * `cn` concatenates, so `rounded-full` and `rounded-sm` together would leave the
 * winner to the stylesheet's order.
 */
function TooltipKey({ color, shape = 'rect' }: { color?: string; shape?: 'line' | 'rect' }) {
  if (!color) {
    return <span className="w-2.5 shrink-0" aria-hidden="true" />;
  }
  return (
    <span
      aria-hidden="true"
      className={shape === 'line' ? 'h-0.5 w-2.5 shrink-0 rounded-full' : 'size-2.5 shrink-0 rounded-sm'}
      style={{ backgroundColor: color }}
    />
  );
}
