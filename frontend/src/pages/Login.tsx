import { useState } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { useMutation, useQuery } from '@tanstack/react-query';

import { useAuth } from '../auth/useAuth';
import { AuthShell, AuthSwitch } from '../components/layout/AuthShell';
import { Button } from '../components/ui/Button';
import { Field, FormError, Input } from '../components/ui/Field';
import { authApi } from '../lib/api';
import { qk } from '../lib/queryClient';

/** Where to land after signing in. `ProtectedRoute` puts the interrupted page here. */
function returnTo(state: unknown): string {
  if (state && typeof state === 'object' && 'from' in state) {
    const from = (state as { from?: unknown }).from;
    // Same-origin paths only. A `from` of `https://elsewhere/` would turn the login
    // form into an open redirect, and it arrives from history state, which is writable.
    if (typeof from === 'string' && from.startsWith('/') && !from.startsWith('//')) {
      return from;
    }
  }
  return '/dashboard';
}

export function Login() {
  const { login, status } = useAuth();
  const location = useLocation();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');

  const { data: providers } = useQuery({
    queryKey: qk.auth.providers(),
    queryFn: authApi.providers,
    staleTime: Infinity,
    retry: false,
  });

  const submit = useMutation({ mutationFn: () => login({ email, password }) });

  // Already signed in - including the moment after this form succeeds, which is what
  // performs the redirect. No `useEffect` and no manual `navigate` needed.
  if (status === 'authenticated') {
    return <Navigate to={returnTo(location.state)} replace />;
  }

  const demo = providers ? !providers.liveGitHub && !providers.liveAi : false;

  /** Fills the form rather than signing in directly: the reader sees what was used. */
  const useDemoAccount = (account: string) => {
    setEmail(account);
    setPassword('password123');
  };

  return (
    <AuthShell
      title="Sign in"
      subtitle="Review, security and delivery metrics for every pull request."
      footer={<AuthSwitch prompt="No account yet?" to="/register" action="Create one" />}
    >
      <form
        className="space-y-4"
        onSubmit={(event) => {
          event.preventDefault();
          submit.mutate();
        }}
      >
        <FormError error={submit.error} />

        <Field label="Email" required>
          {(props) => (
            <Input
              {...props}
              type="email"
              autoComplete="email"
              placeholder="you@company.com"
              value={email}
              onChange={(event) => setEmail(event.target.value)}
            />
          )}
        </Field>

        <Field label="Password" required>
          {(props) => (
            <Input
              {...props}
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
            />
          )}
        </Field>

        <Button type="submit" variant="primary" className="w-full" loading={submit.isPending}>
          Sign in
        </Button>
      </form>

      {providers?.githubOAuthEnabled && providers.githubAuthorizeUrl ? (
        <>
          <Divider />
          {/* A real navigation, not a fetch: the authorize URL is GitHub's and the
              browser has to go there. `<a>` rather than a button for the same reason. */}
          <a
            href={providers.githubAuthorizeUrl}
            className="inline-flex h-9 w-full items-center justify-center gap-2 rounded-lg border border-line-strong bg-raised text-sm font-medium text-ink transition-colors hover:border-brand hover:text-brand-bright"
          >
            <GitHubMark />
            Continue with GitHub
          </a>
        </>
      ) : null}

      {demo ? <DemoHint onUse={useDemoAccount} /> : null}
    </AuthShell>
  );
}

function Divider() {
  return (
    <div className="my-5 flex items-center gap-3" aria-hidden="true">
      <span className="h-px flex-1 bg-line" />
      <span className="text-[11px] font-medium tracking-wider text-ink-3 uppercase">or</span>
      <span className="h-px flex-1 bg-line" />
    </div>
  );
}

/**
 * The seeded accounts, offered as a one-click fill.
 *
 * These are demo-profile fixtures created by `DemoDataSeeder`, not credentials to
 * anything - the whole point of demo mode is that there is nothing behind them. Shown
 * only when both integrations report themselves mocked, so a live deployment never
 * renders this block.
 */
function DemoHint({ onUse }: { onUse: (email: string) => void }) {
  const accounts = [
    { email: 'admin@devflow.dev', role: 'Admin' },
    { email: 'dev@devflow.dev', role: 'Developer' },
    { email: 'viewer@devflow.dev', role: 'Viewer' },
  ];

  return (
    <div className="mt-6 rounded-lg border border-line bg-raised/60 p-3">
      <p className="text-xs text-ink-2">
        Demo mode. Seeded accounts, password <code className="font-mono text-ink">password123</code>:
      </p>
      <div className="mt-2 flex flex-wrap gap-1.5">
        {accounts.map((account) => (
          <button
            key={account.email}
            type="button"
            onClick={() => onUse(account.email)}
            className="rounded-md border border-line-strong px-2 py-1 text-[11px] font-medium text-ink-2 transition-colors hover:border-brand hover:text-brand-bright"
          >
            {account.role}
          </button>
        ))}
      </div>
    </div>
  );
}

function GitHubMark() {
  return (
    <svg viewBox="0 0 16 16" width={16} height={16} fill="currentColor" aria-hidden="true">
      <path d="M8 0a8 8 0 0 0-2.53 15.59c.4.07.55-.17.55-.38v-1.34c-2.23.48-2.7-1.07-2.7-1.07-.36-.93-.89-1.18-.89-1.18-.73-.5.05-.49.05-.49.8.06 1.23.83 1.23.83.72 1.23 1.88.87 2.34.67.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.83-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82a7.6 7.6 0 0 1 4 0c1.53-1.03 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.52.56.83 1.28.83 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48v2.19c0 .21.15.46.55.38A8 8 0 0 0 8 0Z" />
    </svg>
  );
}
