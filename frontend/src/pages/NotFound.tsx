import { Link } from 'react-router-dom';

import { Logo } from '../components/layout/Icon';

/**
 * An unknown URL.
 *
 * Outside the shell, because a URL this app does not recognise is not a page within
 * it - and rendering the sidebar around it implies the reader is somewhere.
 *
 * Two exits rather than one: back to the dashboard for a signed-in reader, and the
 * landing page for whoever followed a stale link from outside.
 */
export function NotFound() {
  return (
    <div className="flex min-h-dvh flex-col items-center justify-center bg-canvas bg-grid px-6 text-center">
      <Logo size={32} />

      <p className="mt-10 text-xs font-semibold tracking-widest text-ink-3 uppercase">404</p>
      <h1 className="mt-3 text-2xl font-semibold text-ink">This page does not exist</h1>
      <p className="mt-2 max-w-sm text-sm text-ink-2">
        The link may be out of date, or the repository or pull request it pointed at may have been
        disconnected.
      </p>

      <div className="mt-8 flex items-center gap-3">
        <Link
          to="/dashboard"
          className="inline-flex h-9 items-center justify-center rounded-lg bg-brand px-4 text-sm font-medium text-white transition-colors hover:bg-brand-deep"
        >
          Go to dashboard
        </Link>
        <Link
          to="/"
          className="inline-flex h-9 items-center justify-center rounded-lg border border-line-strong bg-raised px-4 text-sm font-medium text-ink transition-colors hover:border-brand hover:text-brand-bright"
        >
          Home
        </Link>
      </div>
    </div>
  );
}
