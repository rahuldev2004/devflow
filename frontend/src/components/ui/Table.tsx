import type { ComponentPropsWithoutRef, ReactNode } from 'react';

import { cn } from '../../lib/cn';

/**
 * Table primitives.
 *
 * A real `<table>`, not a grid of divs: rows here are records with columns that mean
 * the same thing down the page, which is what a table is for and what a screen reader
 * announces correctly only from the actual element.
 *
 * Wrap in `CardBodyFlush` - it supplies the horizontal scroll these need on a narrow
 * screen without letting the whole page scroll sideways.
 */

export function Table({ className, children, ...rest }: ComponentPropsWithoutRef<'table'>) {
  return (
    <table className={cn('w-full border-collapse text-sm', className)} {...rest}>
      {children}
    </table>
  );
}

export function THead({ className, children, ...rest }: ComponentPropsWithoutRef<'thead'>) {
  return (
    <thead className={cn('border-b border-line text-left', className)} {...rest}>
      {children}
    </thead>
  );
}

export function TBody({ className, children, ...rest }: ComponentPropsWithoutRef<'tbody'>) {
  return (
    <tbody className={cn('divide-y divide-line', className)} {...rest}>
      {children}
    </tbody>
  );
}

export function TR({
  interactive = false,
  className,
  children,
  ...rest
}: ComponentPropsWithoutRef<'tr'> & { interactive?: boolean }) {
  return (
    <tr className={cn(interactive && 'transition-colors hover:bg-raised/60', className)} {...rest}>
      {children}
    </tr>
  );
}

export function TH({
  align = 'left',
  className,
  children,
  ...rest
}: ComponentPropsWithoutRef<'th'> & { align?: 'left' | 'right' | 'center' }) {
  return (
    <th
      scope="col"
      className={cn(
        'px-4 py-2.5 text-xs font-medium tracking-wide text-ink-3 uppercase',
        align === 'right' && 'text-right',
        align === 'center' && 'text-center',
        className,
      )}
      {...rest}
    >
      {children}
    </th>
  );
}

export function TD({
  align = 'left',
  className,
  children,
  ...rest
}: ComponentPropsWithoutRef<'td'> & { align?: 'left' | 'right' | 'center' }) {
  return (
    <td
      className={cn(
        'px-4 py-3 align-middle text-ink-2',
        align === 'right' && 'text-right',
        align === 'center' && 'text-center',
        className,
      )}
      {...rest}
    >
      {children}
    </td>
  );
}

/**
 * The "nothing here" row.
 *
 * Inside the table rather than replacing it, so the column headers stay put. A list
 * whose headers vanish when a filter matches nothing makes the filter look broken
 * instead of strict.
 */
export function TableEmpty({ colSpan, children }: { colSpan: number; children: ReactNode }) {
  return (
    <tr>
      <td colSpan={colSpan} className="px-4 py-10 text-center text-sm text-ink-3">
        {children}
      </td>
    </tr>
  );
}
