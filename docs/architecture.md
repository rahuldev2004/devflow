# Architecture

How DevFlow is put together, and why it is put together that way. For running it,
see [deployment.md](deployment.md); for the endpoints, [api.md](api.md); for what
demo mode actually does, [demo-mode.md](demo-mode.md).

---

## The one-sentence version

A pull request arrives as a webhook, its changed files are pulled from GitHub and
run through a rule engine, the findings are scored across four dimensions, an AI
reviewer writes the prose, and everything is persisted so the dashboard can ask
questions about it later.

```
GitHub ──webhook──▶ WebhookController ──▶ AnalysisJobQueue
                          │                     │
                    (HMAC verified)             ▼
                                        AnalysisJobProcessor
                                                │
                                                ▼
                                    ┌───── AnalysisPipeline ─────┐
                                    │                            │
                            ReviewWriter  RuleEngine  ScoreCalculator  AiReviewService
                            (open a run)  (44 rules)  (4 dimensions)   (the explanation)
                                    │                            │
                                    └────────▶ database ◀────────┘
                                                     │
                                    REST ────────────┘
                                      │
                                      ▼
                                 React SPA
```

---

## Layers, and the rule about which way they point

```
controller/   HTTP in, DTOs out. No business logic, no entities past the boundary.
service/      transactions, authorisation, orchestration.
analysis/     the rule engine. Knows nothing about HTTP or Spring Data.
ai/           the reviewer. Two implementations behind one interface.
integration/  the GitHub client. Two implementations behind one interface.
repository/   Spring Data. Query methods and hand-written JPQL.
entity/       JPA entities and the enums they use.
dto/          request and response shapes, and nothing else.
```

Dependencies point downward only. A controller may call a service; a service may
not call a controller. `analysis/` has no Spring Data on its imports at all - the
engine is handed plain `SourceFile` objects and returns plain `Finding` objects,
and the persistence happens either side of it in `ReviewWriter`.

That boundary is not decoration. `DefaultAnalysisPipeline` runs the rule engine
with **no transaction open and no managed entity in reach**, so a rule cannot
trigger a lazy load or a stray write however hard it tries. A rule that wants
more context has to be given it explicitly, which is exactly the constraint that
keeps forty-four rules from becoming forty-four ways to touch the database.

`spring.jpa.open-in-view: false` enforces the other half: a lazy collection
touched after the transaction closes throws instead of quietly issuing a query
from the view layer.

---

## The analysis pipeline

`AnalysisPipeline` has one method - `analyze(pullRequestId, trigger, actor)` -
and `DefaultAnalysisPipeline` is only the sequence. Four collaborators, in order:

| Step | Class | What it does |
|---|---|---|
| 1 | `ReviewWriter` | opens a `CodeReview` row in `IN_PROGRESS`, reads the changed files back out as `SourceFile` records |
| 2 | `RuleEngine` | runs every `AnalysisRule` over every file, collecting `Finding` objects |
| 3 | `ScoreCalculator` | turns findings into four scores plus an overall |
| 4 | `AiReviewService` | writes the summary, the risk verdict and the per-finding annotations |

Step 4 is optional and resolved through an `ObjectProvider`. If
`devflow.integrations.ai` names something no bean matches, the AI step is skipped
and the review still completes with its findings and scores. **The findings are
the product; the summary is the polish** - so an unavailable model degrades the
output rather than failing the run.

### The rules

Forty-four rule ids across three families, all prefixed `DF-`:

| Family | Count | Where | How they work |
|---|---|---|---|
| `DF-SEC-*` | 15 | `analysis/rule/SecurityRuleCatalog` | regex over source, each carrying a CWE reference where one applies |
| `DF-QUAL-*`, `DF-PERF-*`, `DF-MAINT-*` (`-0xx`) | 13 | `analysis/rule/PatternRuleCatalog` | declarative `PatternRuleSpec` records - a pattern, a severity, a message |
| `DF-*-0[12]x` | 16 | `analysis/rule/ast`, `analysis/rule/text` | JavaParser AST walks (complexity, nesting, fan-out, query-in-loop, ...) and whole-file text rules (file size, line length, duplicate blocks) |

A pattern rule is data, not code: adding one is a new `PatternRuleSpec` in a
catalog. An AST rule is a class extending `AbstractAstRule`, because "how deeply
is this nested" is not a thing a regex can answer.

Thresholds live in `devflow.analyzer.*` rather than in the rules, so tuning the
engine for a codebase is configuration. That includes the noise caps
(`max-findings-per-file`, `max-findings-per-review`) - without them one generated
file buries every real finding in a review.

### The scores

Four dimensions - quality, security, performance, maintainability - each starting
at 100 and losing `devflow.analyzer.severity-weights[severity]` per finding. They
combine into an overall score using `score-weights`, where **security is weighted
highest at 35**: a leaked credential is not a matter of taste.

---

## Asynchronous analysis

A webhook delivery must be acknowledged in milliseconds; analysing a
thousand-line diff is not a milliseconds job. So `WebhookController` verifies,
records and enqueues, and returns.

`AnalysisJobQueue` has two implementations chosen by `devflow.jobs.queue`:

| Value | Bean | Behaviour |
|---|---|---|
| `memory` | `InMemoryAnalysisJobQueue` | in-process, `devflow.jobs.workers` threads. Needs nothing. Loses queued work on restart. |
| `redis` | `RedisAnalysisJobQueue` | survives a restart, and spreads across instances. |

`AnalysisJobProcessor` retries up to `devflow.jobs.max-attempts` times. The
default is `memory`, which is why `./mvnw spring-boot:run` needs no containers.

---

## Integrations: two implementations, one interface, no code changes

The same shape three times over:

| Interface | Property | Demo | Live |
|---|---|---|---|
| `GitHubClient` | `devflow.integrations.github` | `MockGitHubClient` - JSON fixtures from `resources/mock-data/` | `RestGitHubClient` - GitHub REST API v3 |
| `AiReviewService` | `devflow.integrations.ai` | `HeuristicAiReviewService` - prose assembled from a rule-insight catalog | `LlmAiReviewService` - a real model call |
| `AnalysisJobQueue` | `devflow.jobs.queue` | `InMemoryAnalysisJobQueue` | `RedisAnalysisJobQueue` |

Selected with `@ConditionalOnProperty`. Nothing injects a concrete class, so
switching to live is one environment variable and a restart - no branch in the
application code, and no code path that only exists in demo mode.

The heuristic reviewer is worth a note: it is not a stub that returns
`"looks fine"`. It reads the findings the engine produced and explains them from
`RuleInsightCatalog`, which is why demo mode produces a dashboard with real
prose in it rather than a dashboard with holes.

---

## Security

Stateless JWT. `JwtAuthFilter` reads the bearer token, resolves the user through
`CustomUserDetailsService`, and populates the `SecurityContext`; there is no
session and no CSRF token, because there is no cookie to forge a request with.

**Public paths** are enumerated in `SecurityConfig.PUBLIC_PATHS` and are the
whole list: `/api/auth/**`, `/api/webhooks/github`, `/actuator/health`, the
springdoc paths, and the H2 console (which only exists when the `dev` profile
enables it). Everything else needs a token.

Notable decisions, each of which is the interesting half of a security story:

- **The webhook endpoint is public and authenticated by HMAC.** It has to be
  publicly reachable for GitHub to reach it. `WebhookSignatureVerifier` compares
  with `MessageDigest.isEqual` and **rejects everything when no secret is
  configured** - because a deployment that accepts every delivery looks like it
  is working, which is worse than one that accepts none.
- **`/api/webhooks/deliveries` is `ADMIN`-only**, separately from the receiver
  next to it: the delivery log stores raw payloads.
- **OAuth returns a code, never a token.** After GitHub authenticates someone,
  the browser is redirected to the frontend with a single-use code that expires
  in 60 seconds; the frontend POSTs it to `/api/auth/oauth/exchange` for the real
  JWT. A token in a redirect URL is a token in browser history and in the
  `Referer` header.
- **Stored GitHub tokens are encrypted at rest** with AES-256-GCM
  (`SecretCipher`), versioned with a `v1:` prefix so the algorithm can change
  later without guessing the format of every stored row.
- **Rate limiting** is a filter, not a library: `devflow.rate-limit` caps
  requests per client per minute, with a tighter cap on `/api/auth/**` for
  brute-force resistance, and a bound on how many clients it will track - because
  an attacker chooses how many source addresses there are.
- **`trust-forwarded-for` defaults to false.** Trusting a header the client can
  set turns a per-client limit into no limit at all.
- **Errors never leak internals.** `GlobalExceptionHandler` produces every error
  response; Boot's own error attributes are switched off in `application.yml`.

### The audit trail

`@Audited` on a controller method, read by `AuditAspect`, written by
`AuditWriter`. Failed logins are recorded too - a rejected login is the single
most useful row in `audit_logs`, because it is what credential stuffing looks
like from the inside.

Two constraints the implementation is built around: only `getId` and `getEmail`
are ever reflected off an argument, never `getPassword`; and for a public
endpoint with no authenticated user, the *claimed* email is stored with a null
user foreign key, which keeps a claim distinguishable from a verified identity.

---

## Analytics

Two paths to a number, and the split matters:

- **Live queries** for anything about the present: the dashboard's counts, a
  repository's open findings, a review's severity breakdown.
- **Rolled-up windows** for anything about history. `MetricsRollupService` runs on
  `devflow.analytics.rollup-cron` and writes `developer_metrics` rows keyed by
  (developer, repository, period, period_start).

The team and analytics pages read the rolled-up rows. Recomputing twelve weeks of
per-developer throughput on every page load is the version of this that works
beautifully in a demo and falls over on real data.

`MetricPeriod` owns the window arithmetic - `startOf`, `endOf`, `minusWindows` -
and normalises every window start, so rolling the same week up twice produces the
same `period_start` and the unique constraint collapses them instead of growing a
duplicate every night. It has [its own test suite](../backend/src/test/java/com/devflow/entity/MetricPeriodTest.java)
for exactly that reason: a window that is off by a day produces a chart with a
plausible shape and the wrong values in it.

---

## The data model

Thirteen tables, fourteen enums.

```
organizations
    └── users ──────────────┐
          │                 │
          │           repository_members ─── repositories
          │                                        │
          │                                  pull_requests
          │                                        │
          │                          ┌─────────────┼──────────────┐
          │                    pull_request_files   code_reviews   │
          │                                              │        │
          │                              ┌───────────────┼────────┴──────┐
          │                       review_findings   security_findings   ai_reviews
          │
    developer_metrics (rolled up)      audit_logs      webhook_events
```

Every table has a UUID primary key. Enums are stored as strings, not ordinals -
an ordinal column turns a reordered enum into silently wrong data.

Schema management differs by profile on purpose: `create-drop` in `dev`, `update`
in `postgres`, and **`validate` in `prod`**, where the schema is owned by
migrations rather than by Hibernate.

---

## The frontend

React 19 + TypeScript + Vite + Tailwind v4. Seventeen pages, ~12,700 lines.

```
src/
├── pages/        one file per route
├── components/
│   ├── layout/   AppShell, Sidebar, Topbar, UserMenu, Icon, nav
│   ├── ui/       Button, Card, Table, Badge, Modal, Score, States, Toast, ...
│   └── charts/   Sparkline, LineChart, BarChart, DonutChart, RadarChart,
│                 HeatStrip - plus ChartFrame, ChartTooltip, geometry, useSize
├── auth/         AuthProvider, ProtectedRoute, RoleGate, useAuth
├── lib/          http (axios + interceptors), api, queryClient, format, scores, cn
└── types/api.ts  hand-written mirrors of the backend DTOs
```

Four things worth knowing before editing it:

**The charts are hand-written SVG.** No charting library. Six chart types over a
shared `ChartFrame`, `ChartTooltip`, `geometry.ts` and `useSize`. That is a
deliberate trade: a chart library is a large dependency, a styling fight, and a
fixed set of opinions about axes and legends.

**`lib/cn.ts` is `parts.filter(Boolean).join(' ')`** - not `clsx`, not
`tailwind-merge`. Later classes do **not** win. Every variant spells out its own
complete class string, because Tailwind generates utilities by scanning source for
literal strings and a class name built from a template produces no CSS at all.

**Nullable is optional.** `spring.jackson.default-property-inclusion: non_null`
means a null field is *absent* from the JSON, so every nullable backend field is
`field?: T` in `types/api.ts`.

**Untrusted data is treated as data.** Series names, category labels, rule
descriptions and email addresses come from the database and are rendered as text
children, never `innerHTML`. Anything reaching an `href` is validated first, not
interpolated - `Security.tsx` builds its MITRE link from the captured digits of
`/^CWE-(\d+)$/` and returns `undefined` otherwise, because interpolating a stored
string into a URL unchecked is how a `javascript:` URL ends up one click away.

State: TanStack Query for everything server-owned, React context for the two
things that are not (the session, and toasts).

---

## What is deliberately not here

- **No message broker.** Redis is the queue when one is wanted. Kafka for a
  webhook every few minutes would be infrastructure as decoration.
- **No microservices.** One deployable. The blueprint's boundaries are packages,
  which is where boundaries belong until they have to be network calls.
- **No frontend test framework.** Honest gap, and named as one in
  [deployment.md](deployment.md#known-gaps).
- **No database migrations yet.** `prod` is configured for `validate`, which
  means migrations are required before a real deployment. Also named as a gap.
