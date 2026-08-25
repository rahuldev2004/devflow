import type { ReactNode } from 'react';

import { cn } from '../../lib/cn';
import { ApiError } from '../../lib/http';
import { Button } from './Button';

/**
 * The three states every query has besides "here is the data": loading, empty, and
 * failed. Written once so they look the same on all sixteen screens - a page that
 * invents its own spinner is also a page that forgets its own error message.
 */

export function Spinner({ className, label }: { className?: string; label?: string }) {
  return (
    <span
      role="status"
      aria-label={label ?? 'Loading'}
      className={cn(
        'inline-block size-4 animate-spin rounded-full border-2 border-line-strong border-t-brand-bright',
        className,
      )}
    />
  );
}

/**
 * A grey block standing in for content that has not arrived.
 *
 * `animate-pulse` and nothing else. A skeleton that shimmers across a gradient costs
 * a repainting animation on every one of the forty of these a table renders, and it
 * is the sort of thing that makes a fast page feel slow on a laptop on battery.
 */
export function Skeleton({ className }: { className?: string }) {
  return <span className={cn('block animate-pulse rounded bg-raised', className)} aria-hidden="true" />;
}

/** Placeholder rows shaped like the table that is loading. */
export function SkeletonRows({ rows = 5, className }: { rows?: number; className?: string }) {
  return (
    <div className={cn('space-y-2 p-4', className)}>
      {Array.from({ length: rows }, (_, index) => (
        <Skeleton key={index} className="h-9" />
      ))}
    </div>
  );
}

export function SkeletonCards({ count = 3, className }: { count?: number; className?: string }) {
  return (
    <div className={cn('grid gap-4 sm:grid-cols-2 xl:grid-cols-3', className)}>
      {Array.from({ length: count }, (_, index) => (
        <Skeleton key={index} className="h-32 rounded-xl" />
      ))}
    </div>
  );
}

/** Centred spinner for a panel whose height is not known in advance. */
export function LoadingPanel({ label = 'Loading…', className }: { label?: string; className?: string }) {
  return (
    <div className={cn('flex items-center justify-center gap-3 py-12 text-sm text-ink-3', className)}>
      <Spinner />
      <span>{label}</span>
    </div>
  );
}

/**
 * Nothing to show, and why.
 *
 * `action` is the point of this component. "No repositories" is a dead end; "No
 * repositories - Connect one" is the next step, and on a fresh install every list in
 * this app is empty, so these are the first screens a new user actually reads.
 */
export function EmptyState({
  title,
  description,
  action,
  icon,
  className,
}: {
  title: ReactNode;
  description?: ReactNode;
  action?: ReactNode;
  icon?: ReactNode;
  className?: string;
}) {
  return (
    <div className={cn('flex flex-col items-center justify-center px-6 py-14 text-center', className)}>
      {icon ? <div className="mb-3 text-ink-3">{icon}</div> : null}
      <p className="text-sm font-semibold text-ink">{title}</p>
      {description ? <p className="mt-1.5 max-w-sm text-sm text-ink-2">{description}</p> : null}
      {action ? <div className="mt-5">{action}</div> : null}
    </div>
  );
}

/**
 * A failed request.
 *
 * The distinction it draws is the one users care about: a dropped connection ("is the
 * backend running?") is a different problem from a 403, and offering Retry on the
 * second one wastes the reader's time. `ApiError.isRetryable` already knows which is
 * which, so the button follows it rather than a guess made here.
 */
export function ErrorState({
  error,
  onRetry,
  className,
  compact = false,
}: {
  error: unknown;
  onRetry?: () => void;
  className?: string;
  compact?: boolean;
}) {
  const apiError = error instanceof ApiError ? error : null;
  const message = apiError?.message ?? (error instanceof Error ? error.message : 'Something went wrong.');
  const retryable = apiError?.isRetryable ?? true;

  return (
    <div
      role="alert"
      className={cn(
        'flex flex-col items-center justify-center gap-3 text-center',
        compact ? 'px-4 py-6' : 'px-6 py-12',
        className,
      )}
    >
      <div>
        <p className="text-sm font-semibold text-bad">
          {apiError?.isNetwork ? 'Cannot reach the API' : 'Request failed'}
          {apiError && apiError.status > 0 ? <span className="ml-1.5 font-mono text-xs opacity-70">{apiError.status}</span> : null}
        </p>
        <p className="mt-1.5 max-w-md text-sm text-ink-2">{message}</p>
        {apiError && apiError.details.length > 0 ? (
          <ul className="mt-2 space-y-0.5 text-xs text-ink-3">
            {apiError.details.map((detail) => (
              <li key={detail}>{detail}</li>
            ))}
          </ul>
        ) : null}
      </div>

      {onRetry && retryable ? (
        <Button size="sm" onClick={onRetry}>
          Try again
        </Button>
      ) : null}
    </div>
  );
}

/**
 * Loading and error for a query, so a page can go straight to its data.
 *
 * Structurally typed rather than importing `UseQueryResult`, which keeps it usable
 * with a `useQueries` element or a hand-rolled result without a cast.
 *
 * ```tsx
 * <QueryState query={repositories} skeleton={<SkeletonCards />}>
 *   {(data) => <RepositoryGrid repositories={data} />}
 * </QueryState>
 * ```
 *
 * Emptiness is deliberately not handled here: only the page knows whether an empty
 * list means "connect a repository" or "no findings, which is good news".
 */
export function QueryState<T>({
  query,
  children,
  skeleton,
  loadingLabel,
}: {
  query: {
    data: T | undefined;
    isPending: boolean;
    isError: boolean;
    error: unknown;
    refetch: () => unknown;
  };
  children: (data: T) => ReactNode;
  skeleton?: ReactNode;
  loadingLabel?: string;
}) {
  if (query.isError) {
    return <ErrorState error={query.error} onRetry={() => void query.refetch()} />;
  }

  // isPending, not isLoading: a disabled query is pending forever and never loading,
  // and `data === undefined` is the only thing that actually blocks rendering.
  if (query.isPending || query.data === undefined) {
    return <>{skeleton ?? <LoadingPanel label={loadingLabel} />}</>;
  }

  return <>{children(query.data)}</>;
}
