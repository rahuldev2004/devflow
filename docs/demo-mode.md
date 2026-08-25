# Demo mode

DevFlow runs with **no GitHub app, no API key and no database you installed**, and
produces a populated dashboard rather than an empty one. This page explains what
that means, what is real inside it, and what to expect when you switch it off.

```bash
cd backend && ./mvnw spring-boot:run
```

Sign in at http://localhost:5173 (or :3000 under Docker) as
**`admin@devflow.dev` / `password123`**.

---

## Everything is real except the inputs

The important claim, and the one worth checking:

> Nothing writes a score, a finding or a metric row by hand.

The seeder does not fabricate data. It drives the same four code paths a live
installation drives:

| Step | Goes through | Not through |
|---|---|---|
| connect six repositories | `RepositoryService.connect` | a SQL insert |
| import forty-two pull requests | `PullRequestSyncService` | a fixture of PR rows |
| analyse every one of them | the real `AnalysisPipeline` | hard-coded scores |
| build twelve weeks of history | `MetricsRollupService` | hand-written metric rows |

Only the far end is substituted. `MockGitHubClient` answers from JSON in
`backend/src/main/resources/mock-data/` instead of from api.github.com. Everything
downstream of that boundary is production code.

That distinction is what separates a demo from a mockup. Every number on every
screen was computed by the code that will compute it in production - so **a wrong
number in demo mode is a real bug**, not a typo in a fixture. And the analyser's
forty-four rules are genuinely being exercised, against nine source files with
deliberately planted defects, rather than being asserted about.

---

## What gets seeded

| | |
|---|---|
| Organisation | one, shared by every account |
| Users | 5 people + 1 bot author, from `authors.json` |
| Accounts you can log in as | 3 |
| Repositories | 6 (`devflow.demo.repositories`) |
| Pull requests | 42 (`devflow.demo.pull-requests`) |
| Reviews | one completed analysis per pull request with files |
| History | 12 rolled-up windows per period |

### The three accounts

All share the password `password123`.

| Email | Role | Why it exists |
|---|---|---|
| `admin@devflow.dev` | `ADMIN` | sees every repository in the organisation, plus the audit log, webhook deliveries and the queue |
| `dev@devflow.dev` | `DEVELOPER` | connect repositories, trigger analyses, resolve findings |
| `viewer@devflow.dev` | `VIEWER` | read-only - worth a login of its own to check that the gates actually gate |

These three addresses are matched **by value** against the authors in
`mock-data/authors.json`, so the people you sign in as are the people who wrote
the pull requests you are looking at. Change `devflow.demo.admin-email` without
changing `authors.json` and you get a working app whose seeded admin has authored
nothing - not broken, just duller.

The login screen prints these credentials on purpose. They are a fixture, not a
secret: the rows live in an in-memory database that is discarded when the process
stops. And that hint only renders when `GET /api/auth/providers` reports **both**
integrations mocked, so it cannot appear in a live deployment even by accident.

### The repositories

Six, under a fictional `acme-corp`, with a language mix chosen so the analyser's
language handling is actually exercised:

| Repository | Language |
|---|---|
| `acme-corp/payments-api` | Java |
| `acme-corp/identity-service` | Java |
| `acme-corp/orders-service` | Java |
| `acme-corp/reporting-engine` | Java |
| `acme-corp/data-pipelines` | Python |
| `acme-corp/merchant-dashboard` | TypeScript |

### The source files being analysed

Nine, in `mock-data/code-samples/`, stored as `.txt` so they are fixtures rather
than part of the build:

```
AuthTokenUtil.java.txt      OrderProcessor.java.txt     ReportBuilder.java.txt
InvoiceMapper.java.txt      PaymentService.java.txt     UserController.java.txt
apiClient.ts.txt            etl_job.py.txt              formatters.ts.txt
```

Each carries planted defects - a hard-coded credential, a concatenated SQL query,
a query inside a loop, a method nested five deep, a two-hundred-line method - so
that the findings on screen are findings the rule engine located, at line numbers
it computed.

**No real credential appears in any of them.** Every token-shaped string is
truncated to a prefix (`AKIA…`, `ghp_…`, `wJalr…`): enough for a regex to match,
not enough to be a secret. The same rule holds in the rule catalogs and in the AI
insight examples.

---

## Seeder ordering, and why it is not arbitrary

Each step depends on the one before it in a way that fails quietly rather than
loudly if reordered:

1. **Organisation, then people.** The analytics queries scope by the caller's
   organisation. A user with none signs in to a working app with empty charts.
2. **People before pull requests.** `PullRequestSyncService` links an author by
   `githubUsername` and resolves to null when no row matches. Import first and
   every pull request is permanently authored by nobody - which empties the Team
   page for reasons nothing on screen explains.
3. **Analysis after the sync.** The analyser reads `pull_request_files`; a pull
   request with no files on record is skipped, not scored.
4. **Rollup last.** It aggregates pull requests and findings, so both have to
   exist first.

Every one of those is a bug that produces a *plausible* app rather than a broken
one, which is exactly the kind worth writing down.

---

## Simulating a webhook

The **Settings** page has a "Simulate a delivery" section, backed by
`POST /api/demo/simulate-webhook`. It builds a `pull_request` payload in GitHub's
shape, **signs it with the configured webhook secret**, and feeds it through the
same `WebhookService.receive` a real delivery goes through - so it exercises the
signature check, the delivery record, the queue, the worker and the pipeline.

```json
{ "repositoryFullName": "acme-corp/payments-api", "pullRequestNumber": 42, "action": "opened" }
```

Signing rather than bypassing is the point. An endpoint that skipped verification
would be a way to make DevFlow analyse arbitrary repositories, and it would mean
the signature check was first exercised by the first real delivery in production.
So this also happens to be the only thing that tests verification before a real
delivery ever lands.

That is why demo mode can *demonstrate* the asynchronous pipeline instead of
describing it: you press the button, the review goes
`PENDING` → `IN_PROGRESS` → `COMPLETED`, and the dashboard counts move.

The endpoint requires `ADMIN` or `DEVELOPER` - it costs CPU, and GitHub API calls
in live mode - and the Settings section is not rendered at all for a `VIEWER`.

It is registered by `@ConditionalOnProperty` on `devflow.demo.enabled`. In
production it does not exist - not "is disabled", **does not exist** - because
`application-prod.yml` hard-codes `demo.enabled: false` with no environment
override.

---

## Configuration

`application-dev.yml`:

```yaml
devflow:
  demo:
    enabled: true
    admin-email: admin@devflow.dev
    developer-email: dev@devflow.dev
    viewer-email: viewer@devflow.dev
    password: password123
    repositories: 6
    pull-requests: 42
    analyze: true
    rollup: true
```

| Key | Effect of turning it off |
|---|---|
| `analyze: false` | repositories and pull requests, but no reviews, findings or scores. Much faster startup, and most screens go empty |
| `rollup: false` | no history - the Team and Analytics pages have nothing to chart until the nightly job runs |
| `repositories` / `pull-requests` | fewer rows, proportionally faster startup |

The seeder is **off by default** in `DemoProperties` and switched on only by a
profile. That default is the safety property: no misconfiguration can seed
fabricated pull requests into a real database.

On the `postgres` profile it is `${DEMO_ENABLED:true}`, so
`docker compose up` gives you the same seeded app on real Postgres, in a volume
that survives a restart. Set `DEMO_ENABLED=false` for an empty one.

---

## Turning it off

Two switches, independent of each other:

```bash
GITHUB_MODE=rest        # instead of mock
AI_MODE=llm             # instead of heuristic
```

Both are `@ConditionalOnProperty` bean selections, so nothing in the application
code branches on them and there is no code path that only exists in demo mode.
[deployment.md](deployment.md#switching-to-live-github-and-a-live-model) has the
credentials each one needs.

### What changes, and what does not

`GITHUB_MODE=rest` changes where repositories, pull requests and file patches
come from. It does not change how they are analysed.

`AI_MODE=llm` changes **only** who writes the prose. And this is the part worth
being precise about, because it is easy to assume demo mode means fake findings:

| | `heuristic` | `llm` |
|---|---|---|
| findings | the rule engine | the rule engine - identical |
| line numbers, severities, CWE ids | the rule engine | the rule engine - identical |
| the four scores + overall | `ScoreCalculator` | `ScoreCalculator` - identical |
| the review summary | assembled from `RuleInsightCatalog` | written by a model |
| per-finding explanations | the catalog's entry for that rule id | written by a model |
| the risk verdict | derived from severity counts | the model's judgement |

`HeuristicAiReviewService` is not a stub returning `"looks fine"`. It reads the
findings the engine produced and explains them from a catalog keyed by rule id -
which is why demo mode produces a dashboard with real prose in it rather than a
dashboard with holes where the prose goes.

The practical consequence: **switching to a live model does not change any number
on any screen.** If a score looks wrong in demo mode, it is wrong in production
too.

### If the model is unavailable

The AI step is resolved through an `ObjectProvider`, and the pipeline skips it
when no bean matches. A review still completes, with its findings and its scores,
and no summary. The findings are the product; the summary is the polish.

---

## Where the fixtures live

```
backend/src/main/resources/mock-data/
├── authors.json          5 people + 1 bot; emails match the demo accounts
├── repositories.json     the six repositories, with GitHub-shaped metadata
├── pull-requests.json    42 pull requests with titles, branches, states, authors
├── code-samples.json     which sample file backs which changed path
└── code-samples/         9 source files with planted defects
```

The JSON is shaped like GitHub's REST responses, not like DevFlow's entities -
`full_name`, `html_url`, `additions`, `deletions`, snake_case throughout. That is
deliberate: `MockGitHubClient` deserialises into the same
`GitHubRepositoryDto` / `GitHubPullRequestDto` / `GitHubUserDto` records that
`RestGitHubClient` deserialises real responses into, so the mapping code from
GitHub's shape into DevFlow's is the code under test in demo mode, not something
skipped by it.

One consequence worth knowing: the fixtures carry **no `avatar_url`**, so the demo
loads no remote images at all. `Avatar` draws initials instead. That is why the
Content-Security-Policy in `frontend/docker/headers.conf` only needs to name
`avatars.githubusercontent.com` for live mode.
