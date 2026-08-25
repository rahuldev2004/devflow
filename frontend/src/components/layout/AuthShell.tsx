import { Link } from 'react-router-dom';
import type { ReactNode } from 'react';

import { Logo } from './Icon';

/**
 * The frame around Login, Register and the OAuth callback.
 *
 * Centred and narrow, with no navigation at all - there is nowhere to navigate to
 * yet, and a sidebar full of links that all bounce back here is worse than none.
 *
 * `<main>` rather than a plain div, and the heading is an `<h1>`: these are the only
 * screens in the app a search engine or a screen reader might land on cold.
 */
export function AuthShell({
  title,
  subtitle,
  footer,
  children,
}: {
  title: string;
  subtitle?: ReactNode;
  /** The "no account yet?" line under the card. */
  footer?: ReactNode;
  children: ReactNode;
}) {
  return (
    <div className="flex min-h-dvh flex-col items-center justify-center bg-canvas bg-grid px-4 py-10">
      <Link to="/" aria-label="DevFlow home">
        <Logo size={32} />
      </Link>

      <main className="animate-rise mt-8 w-full max-w-sm rounded-2xl border border-line bg-surface p-6 shadow-xl shadow-black/30 sm:p-8">
        <h1 className="text-lg font-semibold text-ink">{title}</h1>
        {subtitle ? <p className="mt-1.5 text-sm text-ink-2">{subtitle}</p> : null}

        <div className="mt-6">{children}</div>
      </main>

      {footer ? <div className="mt-5 text-sm text-ink-2">{footer}</div> : null}
    </div>
  );
}

/** The `Sign in` / `Create one` link under the card. Same shape on both screens. */
export function AuthSwitch({ prompt, to, action }: { prompt: string; to: string; action: string }) {
  return (
    <p>
      {prompt}{' '}
      <Link to={to} className="font-medium text-brand-bright transition-colors hover:text-ink">
        {action}
      </Link>
    </p>
  );
}
