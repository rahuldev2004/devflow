import { useId, useState } from 'react';
import type { ReactNode } from 'react';

import { cn } from '../../lib/cn';
import { Table, TBody, TD, TH, THead, TR } from '../ui/Table';

/**
 * What wraps every chart in the kit.
 *
 * Three things belong here rather than in six chart components, because getting them
 * right once is the only way they stay right:
 *
 *   - **The legend.** Present whenever there are two or more series, absent for one -
 *     with one series the card's own title names it, and a legend of one is furniture.
 *   - **The table twin.** Every chart can be switched to the numbers behind it. This is
 *     what makes a tooltip an enhancement rather than the only way to read a value,
 *     and it is the whole keyboard and screen-reader story for the denser forms.
 *   - **The empty and stale states.** A chart with nothing to draw says so instead of
 *     drawing empty axes, and a chart being refetched holds its last render at reduced
 *     opacity instead of collapsing to a skeleton.
 *
 * No title: the surrounding `CardHeader` has one, and two headings stacked on one
 * panel is the sort of thing nobody notices until every screen has it.
 */

export interface LegendItem {
  label: string;
  color: string;
  /** Matches the mark: a stroke for lines, a chip for bars, slices and cells. */
  shape?: 'line' | 'rect';
  /** Struck through and dimmed - for a series with no data in the current range. */
  muted?: boolean;
}

/** The numbers behind the chart. Values arrive formatted; this only lays them out. */
export interface ChartTable {
  columns: string[];
  rows: string[][];
  /** Per column. Defaults to left for the first and right for the rest, which is what a value column wants. */
  align?: ('left' | 'right')[];
}

export function ChartFrame({
  label,
  legend,
  table,
  stale = false,
  empty = false,
  emptyMessage = 'Nothing to show for this range',
  height,
  note,
  children,
}: {
  /** Names the chart for the toggle's accessible label - "Show findings by category as a table". */
  label: string;
  legend?: readonly LegendItem[];
  table: ChartTable;
  /** True while a refetch is in flight. Holds the current render rather than replacing it. */
  stale?: boolean;
  empty?: boolean;
  emptyMessage?: string;
  /** Reserves the plot's height for the empty state, so a card does not resize when data arrives. */
  height?: number;
  /** A scale key or unit note, shown beside the legend. */
  note?: ReactNode;
  children: ReactNode;
}) {
  const [asTable, setAsTable] = useState(false);
  const bodyId = useId();
  const items = legend ?? [];

  return (
    <div>
      {(items.length >= 2 || note || !empty) && (
        <div className="mb-3 flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
          <div className="flex flex-wrap items-center gap-x-4 gap-y-1.5">
            {items.length >= 2 ? items.map((item) => <Legend key={item.label} item={item} />) : null}
            {note}
          </div>
          {!empty && (
            <button
              type="button"
              onClick={() => setAsTable((value) => !value)}
              aria-expanded={asTable}
              aria-controls={bodyId}
              aria-label={asTable ? `Show ${label} as a chart` : `Show ${label} as a table`}
              className="shrink-0 rounded-md px-1.5 py-0.5 text-xs font-medium text-ink-3 transition-colors hover:text-ink"
            >
              {asTable ? 'Chart' : 'Table'}
            </button>
          )}
        </div>
      )}

      <div id={bodyId}>
        {empty ? (
          <div
            className="flex items-center justify-center rounded-lg border border-dashed border-line text-sm text-ink-3"
            style={{ minHeight: height ?? 160 }}
          >
            {emptyMessage}
          </div>
        ) : asTable ? (
          <ChartTableView table={table} />
        ) : (
          // `transition-opacity` and not a spinner: the numbers on screen are the last
          // ones the server gave us, they are dimmed to say "being checked", and they
          // stay legible the whole time.
          <div className={cn('transition-opacity duration-200', stale && 'opacity-50')}>{children}</div>
        )}
      </div>
    </div>
  );
}

function Legend({ item }: { item: LegendItem }) {
  return (
    <span className={cn('flex items-center gap-1.5 text-xs', item.muted ? 'text-ink-3' : 'text-ink-2')}>
      <span
        aria-hidden="true"
        className={item.shape === 'line' ? 'h-0.5 w-3 shrink-0 rounded-full' : 'size-2.5 shrink-0 rounded-sm'}
        style={{ backgroundColor: item.color, opacity: item.muted ? 0.45 : 1 }}
      />
      <span className={cn('truncate', item.muted && 'line-through')}>{item.label}</span>
    </span>
  );
}

/**
 * The chart's data as a table.
 *
 * Scrolls inside its own box and caps its height, because the table twin of a
 * ninety-day line chart is ninety rows and it should not push the rest of the page
 * down when somebody opens it to check one number.
 */
function ChartTableView({ table }: { table: ChartTable }) {
  const align = table.align ?? table.columns.map((_, index) => (index === 0 ? 'left' : 'right'));

  return (
    <div className="max-h-72 overflow-auto rounded-lg border border-line">
      <Table>
        <THead className="sticky top-0 z-10 bg-surface">
          <TR>
            {table.columns.map((column, index) => (
              <TH key={column} align={align[index] ?? 'right'} className="px-3 py-2">
                {column}
              </TH>
            ))}
          </TR>
        </THead>
        <TBody>
          {table.rows.map((row, rowIndex) => (
            <TR key={rowIndex}>
              {row.map((cell, cellIndex) => (
                <TD
                  key={cellIndex}
                  align={align[cellIndex] ?? 'right'}
                  className={cn('px-3 py-1.5', cellIndex === 0 && 'text-ink')}
                >
                  {cell}
                </TD>
              ))}
            </TR>
          ))}
        </TBody>
      </Table>
    </div>
  );
}
