import { cn } from '../../lib/cn';

/**
 * The one icon component, fed a path from {@link ICONS}.
 *
 * Stroked rather than filled, at 1.75 - a filled 18px glyph next to 14px text reads
 * as heavier than the text it labels, and the sidebar is mostly text.
 *
 * `aria-hidden` always. Every icon in this app sits beside its own label, so
 * announcing it would read the destination twice.
 */
export function Icon({ path, size = 18, className }: { path: string; size?: number; className?: string }) {
  return (
    <svg
      viewBox="0 0 24 24"
      width={size}
      height={size}
      fill="none"
      stroke="currentColor"
      strokeWidth={1.75}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      className={cn('shrink-0', className)}
    >
      <path d={path} />
    </svg>
  );
}

/** The mark on its own - the collapsed sidebar, the favicon's twin, a loading screen. */
export function LogoMark({ size = 28, className }: { size?: number; className?: string }) {
  return (
    <svg viewBox="0 0 32 32" width={size} height={size} aria-hidden="true" className={cn('shrink-0', className)}>
      <rect width={32} height={32} rx={9} fill="var(--color-brand)" />
      {/* A check, because the product's output is a verdict on a change. Drawn in
          white rather than `ink`: it sits on the brand fill, not on a surface. */}
      <path
        d="M10 16.5l4 4 8-9"
        fill="none"
        stroke="#ffffff"
        strokeWidth={2.5}
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

/**
 * Mark plus wordmark.
 *
 * The two halves of the name are two colours, which is the whole of the branding
 * here. It is one `<span>` of text either way, so a screen reader says "DevFlow".
 */
export function Logo({ size = 28, className }: { size?: number; className?: string }) {
  return (
    <span className={cn('inline-flex items-center gap-2.5', className)}>
      <LogoMark size={size} />
      <span className="text-base font-semibold tracking-tight text-ink">
        Dev<span className="text-brand-bright">Flow</span>
      </span>
    </span>
  );
}
