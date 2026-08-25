import type { ComponentPropsWithoutRef, ReactNode } from 'react';

import { cn } from '../../lib/cn';

/**
 * The panel every screen is built from.
 *
 * Composed rather than configured - `<Card><CardHeader/><CardBody/></Card>` instead
 * of a `Card` with `title`, `subtitle`, `actions`, `footer` and `noPadding` props.
 * Once a panel needs a filter row between its header and its table, the props
 * version needs a `beforeBody` prop, and shortly after that it is a layout engine.
 */

export function Card({ className, children, ...rest }: ComponentPropsWithoutRef<'section'>) {
  return (
    <section
      className={cn('rounded-xl border border-line bg-surface', className)}
      {...rest}
    >
      {children}
    </section>
  );
}

/**
 * Title on the left, controls on the right.
 *
 * `min-w-0` on the text column is not decoration: without it a long repository name
 * pushes the actions off the card instead of truncating, because a flex child's
 * default minimum width is its content.
 */
export function CardHeader({
  title,
  subtitle,
  actions,
  className,
}: {
  title: ReactNode;
  subtitle?: ReactNode;
  actions?: ReactNode;
  className?: string;
}) {
  return (
    <header
      className={cn(
        'flex flex-wrap items-start justify-between gap-3 border-b border-line px-5 py-4',
        className,
      )}
    >
      <div className="min-w-0">
        <h2 className="truncate text-sm font-semibold text-ink">{title}</h2>
        {subtitle ? <p className="mt-1 text-xs text-ink-2">{subtitle}</p> : null}
      </div>
      {actions ? <div className="flex shrink-0 items-center gap-2">{actions}</div> : null}
    </header>
  );
}

export function CardBody({ className, children, ...rest }: ComponentPropsWithoutRef<'div'>) {
  return (
    <div className={cn('px-5 py-4', className)} {...rest}>
      {children}
    </div>
  );
}

/** For a table, which brings its own edge-to-edge padding. */
export function CardBodyFlush({ className, children, ...rest }: ComponentPropsWithoutRef<'div'>) {
  return (
    <div className={cn('overflow-x-auto', className)} {...rest}>
      {children}
    </div>
  );
}

export function CardFooter({ className, children, ...rest }: ComponentPropsWithoutRef<'div'>) {
  return (
    <div
      className={cn('flex flex-wrap items-center justify-between gap-3 border-t border-line px-5 py-3', className)}
      {...rest}
    >
      {children}
    </div>
  );
}

/**
 * The number tile that runs across the top of most screens.
 *
 * `tabular-nums` comes from the base layer, so a row of these does not shift as the
 * digits change. `hint` is for the comparison the number needs to mean anything -
 * "+3 this week" beside 18 open findings.
 */
export function StatCard({
  label,
  value,
  hint,
  accent,
  icon,
  className,
}: {
  label: ReactNode;
  value: ReactNode;
  hint?: ReactNode;
  /** A text colour class from `scores.ts`, when the number itself carries a verdict. */
  accent?: string;
  icon?: ReactNode;
  className?: string;
}) {
  return (
    <div className={cn('rounded-xl border border-line bg-surface p-4', className)}>
      <div className="flex items-center justify-between gap-2">
        <p className="truncate text-xs font-medium tracking-wide text-ink-3 uppercase">{label}</p>
        {icon ? <span className="shrink-0 text-ink-3">{icon}</span> : null}
      </div>
      <p className={cn('mt-2 text-2xl leading-none font-semibold', accent ?? 'text-ink')}>{value}</p>
      {hint ? <p className="mt-2 text-xs text-ink-2">{hint}</p> : null}
    </div>
  );
}

/** Section heading for the space between cards, where a `CardHeader` has no card. */
export function SectionHeading({
  title,
  subtitle,
  actions,
  className,
}: {
  title: ReactNode;
  subtitle?: ReactNode;
  actions?: ReactNode;
  className?: string;
}) {
  return (
    <div className={cn('flex flex-wrap items-end justify-between gap-3', className)}>
      <div className="min-w-0">
        <h1 className="truncate text-lg font-semibold text-ink">{title}</h1>
        {subtitle ? <p className="mt-1 text-sm text-ink-2">{subtitle}</p> : null}
      </div>
      {actions ? <div className="flex shrink-0 items-center gap-2">{actions}</div> : null}
    </div>
  );
}
