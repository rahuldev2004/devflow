import { Link, Navigate, Outlet, useLocation } from 'react-router-dom';
import type { ReactNode } from 'react';

import type { Role } from '../types/api';
import { useAuth } from './useAuth';

/**
 * The gate in front of every signed-in screen.
 *
 * Works as a layout route wrapping an `<Outlet/>`, or around explicit children:
 *
 * ```tsx
 * <Route element={<ProtectedRoute />}>          // any signed-in user
 * <Route element={<ProtectedRoute roles={['ADMIN']} />}>
 * ```
 *
 * This is convenience, not security. Every one of these endpoints checks the caller
 * on the server; all this does is avoid rendering a page that would come back 403.
 */
export function ProtectedRoute({ roles, children }: { roles?: readonly Role[]; children?: ReactNode }) {
  const { status, hasRole } = useAuth();
  const location = useLocation();

  if (status === 'loading') {
    return <SessionLoading />;
  }

  if (status === 'anonymous') {
    /**
     * `replace`, so the back button does not return to a page that will bounce
     * again, and `state.from` so the login screen can finish the journey the user
     * actually started - a deep link to a finding should survive signing in.
     */
    return <Navigate to="/login" replace state={{ from: `${location.pathname}${location.search}` }} />;
  }

  if (roles && roles.length > 0 && !hasRole(...roles)) {
    return <Forbidden />;
  }

  return <>{children ?? <Outlet />}</>;
}

/**
 * Shown while a stored token is being checked.
 *
 * Deliberately almost nothing: this renders for a single round trip on a cold load,
 * and a skeleton of a page the user may not be allowed to see is worse than a quiet
 * pause.
 */
function SessionLoading() {
  return (
    <div className="flex min-h-screen items-center justify-center bg-canvas">
      <div className="flex items-center gap-3 text-ink-3">
        <span
          className="size-4 animate-spin rounded-full border-2 border-line-strong border-t-brand-bright"
          aria-hidden="true"
        />
        <span className="text-sm">Restoring your session…</span>
      </div>
    </div>
  );
}

/**
 * A wrong-role landing.
 *
 * Rendered in place rather than redirected. A redirect needs a destination this user
 * is allowed to see, and picking one is guesswork - send a VIEWER to a dashboard
 * that is itself gated and the two routes bounce the user between them forever.
 * Saying plainly what happened also beats a silent redirect, which reads as a broken
 * link.
 */
function Forbidden() {
  return (
    <div className="flex min-h-screen items-center justify-center bg-canvas px-6">
      <div className="max-w-md rounded-xl border border-line bg-surface p-8 text-center">
        <p className="text-xs font-semibold tracking-widest text-ink-3 uppercase">403</p>
        <h1 className="mt-3 text-lg font-semibold text-ink">Not available to your role</h1>
        <p className="mt-2 text-sm text-ink-2">
          This screen is restricted. Ask an administrator if you need access to it.
        </p>
        <Link
          to="/dashboard"
          className="mt-6 inline-flex items-center justify-center rounded-lg border border-line-strong px-4 py-2 text-sm font-medium text-ink transition-colors hover:border-brand hover:text-brand-bright"
        >
          Back to dashboard
        </Link>
      </div>
    </div>
  );
}
