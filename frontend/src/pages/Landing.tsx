import { Link } from 'react-router-dom';

import { useAuth } from '../auth/useAuth';
import { Logo } from '../components/layout/Icon';
import { DETAIL_DIMENSIONS, chartColor } from '../lib/scores';

/**
 * The four scored dimensions, read from the same constant the app scores with.
 *
 * Not retyped as marketing copy. `DETAIL_DIMENSIONS` is what `AnalysisService` fills in
 * and what every score ring in the app renders, so a dimension renamed there is renamed
 * here - and a landing page promising a fifth dimension nobody implemented is not
 * possible.
 */
function Dimensions() {
  return (
    <section className="mx-auto max-w-6xl px-5 py-16 sm:py-20">
      <h2 className="text-center text-2xl font-semibold tracking-tight text-ink">
        Four scores, and the reasons behind each one
      </h2>
      <p className="mx-auto mt-3 max-w-xl text-center text-sm text-ink-2">
        Every finding names the file, the line and the rule it came from, with a suggested fix and an
        estimate of how long it takes.
      </p>

      <ul className="mt-10 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {DETAIL_DIMENSIONS.map((dimension, index) => (
          <li key={dimension.key} className="rounded-xl border border-line bg-surface p-5">
            {/* The chart palette in assignment order, never skipping a slot - the
                separation between these colours is only guaranteed for neighbours. */}
            <span
              className="block h-1 w-8 rounded-full"
              style={{ backgroundColor: chartColor(index) }}
              aria-hidden="true"
            />
            <h3 className="mt-4 text-sm font-semibold text-ink">{dimension.label}</h3>
            <p className="mt-1.5 text-xs leading-relaxed text-ink-2">{dimension.hint}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}

const STEPS = [
  {
    title: 'Connect a repository',
    body: 'Pick one from your GitHub account, or use a seeded repository in demo mode. DevFlow registers a webhook and imports the open pull requests.',
  },
  {
    title: 'A pull request opens',
    body: 'The webhook arrives, the change is queued, and a worker analyses every changed file — static rules first, then the AI reviewer over what they found.',
  },
  {
    title: 'You get a verdict',
    body: 'Four scores, a ranked list of findings, and a recommendation to approve or request changes. Triage each finding and the metrics follow.',
  },
];

function HowItWorks() {
  return (
    <section className="border-y border-line bg-surface/40">
      <div className="mx-auto max-w-6xl px-5 py-16 sm:py-20">
        <h2 className="text-center text-2xl font-semibold tracking-tight text-ink">How it works</h2>

        <ol className="mt-10 grid gap-6 md:grid-cols-3">
          {STEPS.map((step, index) => (
            <li key={step.title} className="relative">
              {/* The number in ink on a tinted disc, not in a series colour - it is a
                  sequence marker, and text never wears the data palette. */}
              <span className="inline-flex size-8 items-center justify-center rounded-full bg-brand/15 text-sm font-semibold text-brand-bright">
                {index + 1}
              </span>
              <h3 className="mt-4 text-sm font-semibold text-ink">{step.title}</h3>
              <p className="mt-1.5 text-sm leading-relaxed text-ink-2">{step.body}</p>
            </li>
          ))}
        </ol>
      </div>
    </section>
  );
}

/**
 * The public front page.
 *
 * Says what the product does and gets out of the way. No screenshots and no marquee -
 * the honest demonstration is the demo mode itself, which is two clicks away and
 * populated with real analyser output rather than mock-ups.
 */
export function Landing() {
  const { status } = useAuth();
  const signedIn = status === 'authenticated';

  return (
    <div className="min-h-dvh bg-canvas">
      <header className="mx-auto flex h-16 w-full max-w-6xl items-center justify-between px-5">
        <Logo />

        <nav aria-label="Account" className="flex items-center gap-2">
          {signedIn ? (
            <Link
              to="/dashboard"
              className="inline-flex h-9 items-center rounded-lg bg-brand px-4 text-sm font-medium text-white transition-colors hover:bg-brand-deep"
            >
              Open dashboard
            </Link>
          ) : (
            <>
              <Link
                to="/login"
                className="inline-flex h-9 items-center rounded-lg px-3 text-sm font-medium text-ink-2 transition-colors hover:text-ink"
              >
                Sign in
              </Link>
              <Link
                to="/register"
                className="inline-flex h-9 items-center rounded-lg bg-brand px-4 text-sm font-medium text-white transition-colors hover:bg-brand-deep"
              >
                Get started
              </Link>
            </>
          )}
        </nav>
      </header>

      <main>
        <section className="relative overflow-hidden bg-grid">
          {/* A single soft brand glow behind the headline. One gradient, not three:
              the page's job is to be read, and every layer of decoration behind text
              costs contrast. */}
          <div
            aria-hidden="true"
            className="pointer-events-none absolute -top-40 left-1/2 h-80 w-[42rem] -translate-x-1/2 rounded-full bg-brand/20 blur-3xl"
          />

          <div className="relative mx-auto max-w-3xl px-5 py-20 text-center sm:py-28">
            <span className="inline-flex items-center gap-2 rounded-full border border-line-strong bg-raised px-3 py-1 text-xs font-medium text-ink-2">
              <span className="size-1.5 rounded-full bg-good" aria-hidden="true" />
              Runs end to end with no API keys
            </span>

            <h1 className="mt-6 text-3xl font-semibold tracking-tight text-ink sm:text-5xl sm:leading-[1.1]">
              Every pull request reviewed
              <span className="text-brand-bright"> before anyone opens it</span>
            </h1>

            <p className="mx-auto mt-5 max-w-xl text-base text-ink-2 sm:text-lg">
              DevFlow scores each change on quality, security, performance and maintainability,
              explains what it found line by line, and tracks whether your team is getting faster.
            </p>

            <div className="mt-9 flex flex-col items-center justify-center gap-3 sm:flex-row">
              <Link
                to={signedIn ? '/dashboard' : '/register'}
                className="inline-flex h-11 w-full items-center justify-center rounded-lg bg-brand px-6 text-sm font-medium text-white transition-colors hover:bg-brand-deep sm:w-auto"
              >
                {signedIn ? 'Open dashboard' : 'Start reviewing'}
              </Link>
              <Link
                to="/login"
                className="inline-flex h-11 w-full items-center justify-center rounded-lg border border-line-strong bg-raised px-6 text-sm font-medium text-ink transition-colors hover:border-brand hover:text-brand-bright sm:w-auto"
              >
                Sign in to the demo
              </Link>
            </div>

            <p className="mt-4 text-xs text-ink-3">
              Demo mode seeds six repositories and forty-two pull requests, analysed by the real engine.
            </p>
          </div>
        </section>
        <Dimensions />
        <HowItWorks />
      </main>

      <footer className="border-t border-line">
        <div className="mx-auto flex max-w-6xl flex-col items-center justify-between gap-3 px-5 py-8 text-xs text-ink-3 sm:flex-row">
          <span>DevFlow — AI-powered code review and developer analytics.</span>
          <span>Spring Boot · PostgreSQL · React</span>
        </div>
      </footer>
    </div>
  );
}
