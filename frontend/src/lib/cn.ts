/**
 * Joins class names, dropping anything falsy.
 *
 * ```ts
 * cn('rounded-lg border', active && 'border-brand', className)
 * ```
 *
 * Not `clsx`, and not `tailwind-merge`. The first is twelve lines of code as a
 * dependency; the second solves a problem this codebase avoids differently.
 *
 * The caveat is worth stating, because it is the one way this bites: **later classes
 * do not win**. `cn('p-2', 'p-4')` emits both, and which applies is decided by their
 * order in Tailwind's stylesheet, not by their order here. So components take a
 * `className` for additions - a margin, a width, a grid position - and expose a
 * `variant` prop for anything that would otherwise be overridden. Where a caller
 * genuinely must replace a base class, the component takes the value as a prop
 * instead.
 */
export function cn(...parts: (string | false | null | undefined)[]): string {
  return parts.filter(Boolean).join(' ');
}
