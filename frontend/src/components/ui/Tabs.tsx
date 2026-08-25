import type { ReactNode } from 'react';
import { NavLink } from 'react-router-dom';

import { cn } from '../../lib/cn';
import { formatNumber } from '../../lib/format';

/**
 * Tabs, in two forms: in-page state, and one route per tab.
 *
 * Which to use is not a style choice. If a tab is worth linking to or reloading into -
 * "the security findings of this review" - it is a route, and `TabLinks` puts it in
 * the URL. If it is a view of data already loaded, `Tabs` keeps it out of the history
 * so the back button still leaves the page.
 */

export interface TabItem<T extends string> {
  value: T;
  label: ReactNode;
  /** Rendered as a pill after the label. Zero shows, so an emptied tab does not resize. */
  count?: number;
  disabled?: boolean;
}

const TAB_BASE =
  'relative -mb-px inline-flex items-center gap-2 whitespace-nowrap border-b-2 px-3 py-2.5 text-sm font-medium transition-colors disabled:pointer-events-none disabled:opacity-40';
const TAB_ACTIVE = 'border-brand text-ink';
const TAB_IDLE = 'border-transparent text-ink-2 hover:border-line-strong hover:text-ink';

export function Tabs<T extends string>({
  tabs,
  value,
  onChange,
  className,
}: {
  tabs: readonly TabItem<T>[];
  value: T;
  onChange: (value: T) => void;
  className?: string;
}) {
  /**
   * Left/right arrows move between tabs, as the tab pattern requires: the tablist is
   * a single stop in the tab order, and the arrows choose within it. Without this a
   * keyboard user has to press Tab past every panel heading to reach the next tab.
   */
  const move = (direction: -1 | 1) => {
    const enabled = tabs.filter((tab) => !tab.disabled);
    const index = enabled.findIndex((tab) => tab.value === value);
    const next = enabled[(index + direction + enabled.length) % enabled.length];
    if (next) {
      onChange(next.value);
    }
  };

  return (
    <div
      role="tablist"
      className={cn('scrollbar-none flex gap-1 overflow-x-auto border-b border-line', className)}
      onKeyDown={(event) => {
        if (event.key === 'ArrowRight') {
          event.preventDefault();
          move(1);
        } else if (event.key === 'ArrowLeft') {
          event.preventDefault();
          move(-1);
        }
      }}
    >
      {tabs.map((tab) => {
        const selected = tab.value === value;
        return (
          <button
            key={tab.value}
            type="button"
            role="tab"
            aria-selected={selected}
            // Only the selected tab is reachable by Tab; the arrows do the rest.
            tabIndex={selected ? 0 : -1}
            disabled={tab.disabled}
            onClick={() => onChange(tab.value)}
            className={cn(TAB_BASE, selected ? TAB_ACTIVE : TAB_IDLE)}
          >
            {tab.label}
            {tab.count == null ? null : <TabCount count={tab.count} active={selected} />}
          </button>
        );
      })}
    </div>
  );
}

export function TabLinks({
  tabs,
  className,
  end = false,
}: {
  tabs: readonly { to: string; label: ReactNode; count?: number }[];
  className?: string;
  /**
   * Pass true when a tab's path is a prefix of its siblings'. Without it the parent
   * tab stays lit on every child route and two tabs look selected at once.
   */
  end?: boolean;
}) {
  return (
    <div className={cn('scrollbar-none flex gap-1 overflow-x-auto border-b border-line', className)}>
      {tabs.map((tab) => (
        <NavLink key={tab.to} to={tab.to} end={end} className={({ isActive }) => cn(TAB_BASE, isActive ? TAB_ACTIVE : TAB_IDLE)}>
          {({ isActive }) => (
            <>
              {tab.label}
              {tab.count == null ? null : <TabCount count={tab.count} active={isActive} />}
            </>
          )}
        </NavLink>
      ))}
    </div>
  );
}

function TabCount({ count, active }: { count: number; active: boolean }) {
  return (
    <span
      className={cn(
        'rounded-full px-1.5 py-0.5 text-[11px] leading-none font-semibold tabular-nums',
        active ? 'bg-brand/20 text-brand-bright' : 'bg-raised text-ink-3',
      )}
    >
      {formatNumber(count)}
    </span>
  );
}
