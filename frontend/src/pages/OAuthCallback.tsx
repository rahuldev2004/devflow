import { useEffect, useRef } from 'react';
import { Link, Navigate, useSearchParams } from 'react-router-dom';
import { useMutation } from '@tanstack/react-query';

import { useAuth } from '../auth/useAuth';
import { AuthShell } from '../components/layout/AuthShell';
import { FormError } from '../components/ui/Field';
import { Spinner } from '../components/ui/States';

/**
 * Where GitHub sends the browser back to.
 *
 * The URL carries either `?code=` to exchange or `?error=` to explain, and this screen
 * is only ever on screen for one round trip - so it says what it is doing rather than
 * rendering a skeleton of a page nobody will see.
 *
 * The exchange runs exactly once. An authorization code is single-use, so a second
 * attempt gets a 400 from GitHub and the user sees a failure for a sign-in that
 * actually worked. StrictMode runs every effect twice in development, which makes that
 * the default behaviour rather than an edge case - hence the ref, not a state flag: a
 * state update would re-render before the guard was read.
 */
export function OAuthCallback() {
  const { completeOAuth, status } = useAuth();
  const [params] = useSearchParams();
  const started = useRef(false);

  const code = params.get('code');
  const failure = params.get('error');
  const description = params.get('error_description');

  const exchange = useMutation({ mutationFn: (value: string) => completeOAuth(value) });
  // `mutate` is a stable reference in TanStack Query v5, so it can be depended on
  // honestly - the alternative is disabling the exhaustive-deps rule and hoping.
  const { mutate } = exchange;

  useEffect(() => {
    if (!code || failure || started.current) {
      return;
    }
    started.current = true;
    mutate(code);
  }, [code, failure, mutate]);

  if (status === 'authenticated') {
    return <Navigate to="/dashboard" replace />;
  }

  if (failure) {
    return (
      <Problem
        title="GitHub did not complete the sign-in"
        // GitHub's own wording, shown as it arrived. Paraphrasing it would hide the one
        // detail that distinguishes a declined consent screen from a misconfigured app.
        detail={description ?? failure}
      />
    );
  }

  if (!code) {
    return (
      <Problem
        title="This link is incomplete"
        detail="The callback arrived without an authorization code. Start again from the sign-in screen."
      />
    );
  }

  if (exchange.isError) {
    return (
      <AuthShell title="Sign-in failed">
        <FormError error={exchange.error} />
        <BackToLogin />
      </AuthShell>
    );
  }

  return (
    <AuthShell title="Finishing sign-in" subtitle="Exchanging your GitHub authorization for a session.">
      <div className="flex items-center gap-3 text-sm text-ink-2">
        <Spinner />
        <span>One moment…</span>
      </div>
    </AuthShell>
  );
}

function Problem({ title, detail }: { title: string; detail: string }) {
  return (
    <AuthShell title={title}>
      <p className="text-sm text-ink-2">{detail}</p>
      <BackToLogin />
    </AuthShell>
  );
}

function BackToLogin() {
  return (
    <Link
      to="/login"
      replace
      className="mt-6 inline-flex h-9 items-center justify-center rounded-lg border border-line-strong bg-raised px-4 text-sm font-medium text-ink transition-colors hover:border-brand hover:text-brand-bright"
    >
      Back to sign in
    </Link>
  );
}
