import type { ReactNode } from 'react';

import { cn } from '../../lib/cn';
import { formatNumber } from '../../lib/format';
import type { PageResponse } from '../../types/api';

/**
 * Pager for a `PageResponse`.
 *
 * Takes the response's own metadata rather than a page count worked out by the
 * caller. Pages here are 0-based on the wire and 1-based on screen, and doing that
 * conversion in one place is the difference between an off-by-one bug and no bug.
 */

type PageMeta = Pick<PageResponse<unknown>, 'page' | 'size' | 'totalElements' | 'totalPages' | 'first' | 'last'>;

export function Pagination({
  meta,
  onPage,
  className,
  /** What is being counted, for the summary line: "142 findings". */
  unit = 'items',
}: {
  meta: PageMeta;
  onPage: (page: number) => void;
  className?: string;
  unit?: string;
}) {
  const { page, size, totalElements, totalPages, first, last } = meta;

  // Nothing to page through. Rendering the controls anyway leaves a row of dead
  // buttons under every short list.
  if (totalElements === 0 || totalPages <= 1) {
    return null;
  }

  const from = page * size + 1;
  const to = Math.min(totalElements, (page + 1) * size);

  return (
    <div className={cn('flex flex-wrap items-center justify-between gap-3', className)}>
      <p className="text-xs text-ink-3">
        {formatNumber(from)}–{formatNumber(to)} of {formatNumber(totalElements)} {unit}
      </p>

      <nav className="flex items-center gap-1" aria-label="Pagination">
        <Step label="Previous page" disabled={first} onClick={() => onPage(page - 1)}>
          <svg viewBox="0 0 16 16" className="size-3.5" aria-hidden="true">
            <path d="M10 3L5 8l5 5" fill="none" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" />
          </svg>
        </Step>

        {pageWindow(page, totalPages).map((entry, index) =>
          entry === 'gap' ? (
            <span key={`gap-${index}`} className="px-1 text-xs text-ink-3" aria-hidden="true">
              …
            </span>
          ) : (
            <button
              key={entry}
              type="button"
              onClick={() => onPage(entry)}
              aria-current={entry === page ? 'page' : undefined}
              className={cn(
                'h-8 min-w-8 rounded-md px-2 text-xs font-medium tabular-nums transition-colors',
                entry === page
                  ? 'bg-brand text-white'
                  : 'border border-line-strong text-ink-2 hover:border-brand hover:text-ink',
              )}
            >
              {entry + 1}
            </button>
          ),
        )}

        <Step label="Next page" disabled={last} onClick={() => onPage(page + 1)}>
          <svg viewBox="0 0 16 16" className="size-3.5" aria-hidden="true">
            <path d="M6 3l5 5-5 5" fill="none" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" />
          </svg>
        </Step>
      </nav>
    </div>
  );
}

function Step({
  label,
  disabled,
  onClick,
  children,
}: {
  label: string;
  disabled: boolean;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      disabled={disabled}
      onClick={onClick}
      className="flex size-8 items-center justify-center rounded-md border border-line-strong text-ink-2 transition-colors hover:border-brand hover:text-ink disabled:pointer-events-none disabled:opacity-40"
    >
      {children}
    </button>
  );
}

/**
 * The numbers to show: first, last, the current page and one either side, with gaps
 * marked.
 *
 * Fixed width by construction - at most seven entries however many pages there are,
 * so the pager never reflows the footer it sits in. The `>= 2` test on the gap is
 * what stops `1 … 2 3 4` from appearing, where the ellipsis hides a single page.
 */
function pageWindow(page: number, totalPages: number, span = 1): (number | 'gap')[] {
  if (totalPages <= 7) {
    return Array.from({ length: totalPages }, (_, index) => index);
  }

  const pages = new Set<number>([0, totalPages - 1]);
  for (let candidate = page - span; candidate <= page + span; candidate += 1) {
    if (candidate > 0 && candidate < totalPages - 1) {
      pages.add(candidate);
    }
  }

  const sorted = [...pages].sort((a, b) => a - b);
  const result: (number | 'gap')[] = [];

  sorted.forEach((value, index) => {
    const previous = sorted[index - 1];
    if (previous !== undefined && value - previous >= 2) {
      result.push('gap');
    }
    result.push(value);
  });

  return result;
}
