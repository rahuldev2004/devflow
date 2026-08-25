# Deployment and configuration

Four ways to run this, in increasing order of effort. Start with the first one.

| | Command | Needs | Data |
|---|---|---|---|
| **1. dev** | `./mvnw spring-boot:run` | JDK 25 | H2 in memory, seeded, gone at shutdown |
| **2. dev + Vite** | the above plus `npm run dev` | JDK 25, Node 20+ | the same |
| **3. Docker Compose** | `docker compose up --build` | Docker | Postgres in a volume, seeded |
| **4. prod** | your own orchestration | everything below | yours |

Nothing before step 4 needs an API key, a GitHub app, or a database you installed.

---

## 1. The backend alone

```bash
cd backend && ./mvnw spring-boot:run
```

The default profile is `dev`. That gets you H2 in PostgreSQL-compatibility mode
with `ddl-auto: create-drop`, the demo seeder on, and both integrations mocked.

| | |
|---|---|
| API | http://localhost:8080 |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs |
| H2 console | http://localhost:8080/h2-console |
| Health | http://localhost:8080/actuator/health |

The H2 console needs the JDBC URL spelled exactly as `application-dev.yml` has
it, user `sa`, no password:

```
jdbc:h2:mem:devflow;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1
```

`DB_CLOSE_DELAY=-1` is what keeps the database alive between connections instead
of dropping it when the pool closes the last one.

Sign in as `admin@devflow.dev` / `password123`. See
[demo-mode.md](demo-mode.md) for the other two accounts and what gets seeded.

**Tests:** `./mvnw test`. Four test classes - the context load (which is worth
more than it looks: it binds every `@ConfigurationProperties`, resolves every
`@Value`, maps thirteen entities against a real H2 schema and parses every
hand-written JPQL query), the auth service, the webhook signature verifier, and
`MetricPeriod`'s window arithmetic.

---

## 2. The frontend

```bash
cd frontend && npm install && npm run dev
```

http://localhost:5173, proxying `/api` to `localhost:8080` through the Vite dev
server - so the browser sees one origin and CORS never enters the picture.

| Script | What it does |
|---|---|
| `npm run dev` | Vite dev server with HMR |
| `npm run build` | `tsc --noEmit && vite build` - a type error fails the build |
| `npm run typecheck` | just the types |
| `npm run lint` | ESLint |
| `npm run preview` | serve `dist/` locally |

`frontend/.env.example` documents the variables. The only one that matters is
`VITE_API_BASE_URL`, which defaults to `/api`.

**Everything `VITE_`-prefixed is compiled into the bundle and visible to anyone
who opens devtools.** That is not a leak to be careful about, it is how Vite
works - so no secret goes in a `VITE_` variable, ever. The frontend learns what
mode the backend is in by asking `GET /api/auth/providers`, not from its own
build-time configuration.

---

## 3. Docker Compose

```bash
docker compose up --build
```

Four services. No `.env` file needed - every variable has a default and the
defaults are demo mode.

| Service | Port | Notes |
|---|---|---|
| `frontend` | 3000 → 8080 | nginx serving the built SPA, proxying `/api` to `backend` |
| `backend` | 8080 | Spring Boot on the `postgres` profile |
| `postgres` | 5432 | `postgres:16-alpine`, volume `devflow_postgres_data` |
| `redis` | 6379 | `redis:7-alpine`, backs the job queue |

Then: the app on **http://localhost:3000**, the API and Swagger on
**http://localhost:8080**, seeded, sign in as `admin@devflow.dev` /
`password123`.

Infrastructure only, if you would rather run the app from your IDE:

```bash
docker compose up -d postgres redis
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=postgres
```

### Things about the compose file worth knowing

**The frontend listens on 8080 inside the container and is published on 3000.**
The image runs as the `nginx` user, and a non-root process cannot bind a
privileged port. 3000 outside is what `CORS_ALLOWED_ORIGINS` names by default.

**`VITE_API_BASE_URL` is a build argument, not an environment variable.** Vite
inlines `VITE_*` at build time, so changing it needs `--build`, not a restart. It
defaults to the relative `/api` deliberately: the browser calls the frontend's own
origin, nginx forwards to the backend, there is one origin, and CORS never
applies. Setting an absolute URL means the browser talks to `:8080` directly - and
then you must also add that origin to `CORS_ALLOWED_ORIGINS` **and** to
`connect-src` in `frontend/docker/headers.conf`, or the CSP will block the request
the CORS header would have allowed.

**`BACKEND_ORIGIN` is read at container start**, and is where nginx sends `/api`.
It is resolved through Docker's embedded DNS at `127.0.0.11`, which only exists on
a user-defined network - Compose creates one, but a bare `docker run` on the
default bridge does not.

**`/actuator` is deliberately not proxied** through the frontend origin. A public
health endpoint reporting database connectivity is reconnaissance. Requests to
`/actuator/health` on :3000 fall through to the SPA and get HTML, which is
correct.

**The compose file uses `DEVFLOW_INTEGRATIONS_GITHUB` and
`DEVFLOW_INTEGRATIONS_AI`** rather than the shorter `GITHUB_MODE` / `AI_MODE`.
Both work and they mean the same thing: the long form is Spring's relaxed binding
of the property path `devflow.integrations.github`, and it **wins over**
`GITHUB_MODE` because an environment variable outranks a YAML default. Set one
form or the other, not both.

### The images

Both are multi-stage and both run as a non-root user.

`backend/Dockerfile` builds with `maven:3.9-eclipse-temurin-25` and runs on
`eclipse-temurin:25-jre-alpine`. `pom.xml` is copied and `dependency:go-offline`
run before the source, so editing Java does not re-download the world. It uses
the real `mvn` from the base image rather than `./mvnw`, because the wrapper's job
is to bootstrap Maven on a developer machine and the image already ships it. The
entrypoint is `sh -c "exec java $JAVA_OPTS -jar …"` - `sh -c` so `JAVA_OPTS`
expands, `exec` so java stays PID 1 and actually receives `SIGTERM`.

`frontend/Dockerfile` builds with `node:22-alpine` and runs on
`nginx:1.27-alpine`. The build stage runs `npm run build`, which is
`tsc --noEmit && vite build` - **a type error fails the image**, which is the
point of not shipping `vite build` alone.

One honest wart: the build stage runs `npm install`, not `npm ci`. `npm ci` is the
right command and needs a `package-lock.json`, which this repository does not have
yet. Commit one and change that line; the Dockerfile says so at the line in
question.

---

## 4. Production

The `prod` profile is built so that **a missing secret is a failed startup, not a
silent fallback**. `JWT_SECRET`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`,
`CORS_ALLOWED_ORIGINS` and `GITHUB_WEBHOOK_SECRET` have no defaults in
`application-prod.yml`. A deployment that boots with a development secret is
worse than one that refuses to boot.

What `prod` changes:

| | dev / postgres | prod |
|---|---|---|
| `ddl-auto` | `create-drop` / `update` | **`validate`** |
| JWT lifetime | 24 h | 1 h |
| demo seeder | on | **hard-coded off** |
| Swagger UI | on | off unless `SWAGGER_ENABLED=true` |
| Actuator | `health,info,metrics` | `health,info` |
| health details | `when-authorized` | `never` |
| H2 console | on in dev | off |
| job queue | `memory` / `redis` | `redis` |
| GitHub integration | `mock` | **`rest`, hard-coded** |
| `forward-headers-strategy` | – | `framework` |

Two of those are not overridable by an environment variable, on purpose:
`devflow.demo.enabled` is literally `false`, so no misconfiguration can seed
fabricated pull requests into a real database; and
`devflow.integrations.github` is literally `rest`, because a production
deployment reading fixtures off the classpath would look like it was working.

`forward-headers-strategy: framework` matters if you terminate TLS at a load
balancer: without it, generated URLs come out as `http` on the wrong host.

### Before the first production deploy

**Write the migrations.** `ddl-auto: validate` means Hibernate checks the schema
and refuses to change it, so something has to create it. There are no migration
files in this repository yet - see [Known gaps](#known-gaps). Generate the initial
schema by running the `postgres` profile against an empty database with
`JPA_DDL_AUTO=create`, dump it, and check it in as a Flyway or Liquibase
baseline.

**Generate a real JWT secret.** At least 32 bytes:

```bash
openssl rand -base64 48
```

Rotating it invalidates every issued token, which is the intended behaviour.

**Set an encryption key.** `DEVFLOW_SECURITY_ENCRYPTION_KEY` is what
`SecretCipher` uses for the AES-256-GCM encryption of stored GitHub tokens. Left
blank it falls back to SHA-256 of the JWT secret, which works and ties the two
together - rotating the JWT secret then makes every stored GitHub token
undecryptable. Set it separately in production, and note that rotating *it* has
the same effect on stored tokens, so re-linking accounts is the migration path.
Ciphertexts carry a `v1:` prefix so the scheme can change later without guessing
the format of every stored row.

**Set the webhook secret.** `GITHUB_WEBHOOK_SECRET` must match what you gave
GitHub. With no secret configured the receiver **rejects every delivery** - not
"accepts everything", which is the failure mode that looks like success.

**Turn the rate limiter's proxy trust on only if it is true.**
`RATE_LIMIT_TRUST_FORWARDED_FOR=true` is correct behind a proxy that *overwrites*
`X-Forwarded-For`. Behind anything else it lets a client pick its own identity,
which converts a per-client limit into no limit.

**Name your real origin in `CORS_ALLOWED_ORIGINS`** - and if the frontend calls
the API cross-origin, in `connect-src` in `frontend/docker/headers.conf` too.

---

## Environment variables

The root `.env.example` is the full list with defaults. The ones that change
behaviour rather than wiring:

### Core

| Variable | Default | Notes |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `dev` | `dev`, `postgres` or `prod` |
| `SERVER_PORT` | `8080` | |
| `JWT_SECRET` | dev-only string | **no default in `prod`** |
| `JWT_EXPIRATION_MS` | `86400000` | `3600000` in `prod` |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000` | comma-separated |
| `LOG_LEVEL` | `INFO` | `com.devflow` only |
| `SWAGGER_ENABLED` | `true`, `false` in `prod` | |

### Database

| Variable | Default | Notes |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/devflow` | ignored on the `dev` profile |
| `DB_USER` / `DB_PASSWORD` | `devflow` / `devflow` | |
| `JPA_DDL_AUTO` | `update` on `postgres` | forced to `validate` in `prod` |
| `DB_POOL_SIZE` | `10` | `prod` only |

### Integrations

| Variable | Default | Notes |
|---|---|---|
| `GITHUB_MODE` | `mock` | `mock` \| `rest`. Or `DEVFLOW_INTEGRATIONS_GITHUB` |
| `AI_MODE` | `heuristic` | `heuristic` \| `llm`. Or `DEVFLOW_INTEGRATIONS_AI` |
| `GITHUB_CLIENT_ID` / `_SECRET` | empty | enables the OAuth button when both are set |
| `GITHUB_TOKEN` | empty | fallback PAT for users with no linked account |
| `GITHUB_WEBHOOK_SECRET` | `devflow-local-webhook-secret` | **no default in `prod`** |
| `GITHUB_WEBHOOK_CALLBACK_URL` | `http://localhost:8080/api/webhooks/github` | must be publicly reachable for real deliveries |
| `GITHUB_API_BASE_URL` | `https://api.github.com` | change for GitHub Enterprise |
| `AI_PROVIDER` | `anthropic` | `anthropic` \| `openai` |
| `AI_API_KEY` | **empty, no placeholder** | see below |
| `AI_MODEL` | `claude-sonnet-5` | |
| `AI_BASE_URL` | empty | derived from the provider when blank; set it to route through a gateway |
| `OAUTH2_FRONTEND_REDIRECT_URI` | `http://localhost:5173/oauth/callback` | |
| `DEVFLOW_SECURITY_ENCRYPTION_KEY` | empty → derived from `JWT_SECRET` | |

`AI_API_KEY` has **no placeholder default**, and that is deliberate. A
placeholder is how a secret ends up committed: it looks like configuration, so
nobody removes it, and eventually somebody puts a real value in the same place.

### Jobs, analytics, limits

| Variable | Default | Notes |
|---|---|---|
| `JOB_QUEUE` | `memory` | `memory` \| `redis`. `redis` on `postgres` and `prod` |
| `JOB_WORKERS` | `2` | in-process queue only |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | |
| `METRICS_ROLLUP_CRON` | `0 20 2 * * *` | **six fields** - Spring's cron has a seconds column |
| `RATE_LIMIT_ENABLED` | `true` | |
| `RATE_LIMIT_TRUST_FORWARDED_FOR` | `false` | |
| `DEMO_ENABLED` | `true` on `postgres` | ignored in `prod`, which hard-codes it off |

`METRICS_ROLLUP_CRON` is the one that bites. Spring's `@Scheduled` cron takes
**six** fields, not crontab's five, and a five-field value fails at startup rather
than being interpreted generously. `0 20 2 * * *` is 02:20 daily - not 02:00,
because the round hour is where every other scheduled job in the world already
is. Set it to `-` to disable the rollup entirely.

---

## Switching to live GitHub and a live model

No code changes. Both integrations sit behind `@ConditionalOnProperty`.

### Live GitHub

1. Register an OAuth app at https://github.com/settings/developers with the
   callback `http://localhost:8080/login/oauth2/code/github`.
2. Set `GITHUB_CLIENT_ID` and `GITHUB_CLIENT_SECRET`.
3. Set `GITHUB_MODE=rest`.
4. Restart.

The login page grows a GitHub button, because `GET /api/auth/providers` now
reports `githubOAuthEnabled: true`. `GET /api/repositories/connectable` starts
listing what the linked account can actually see.

For real webhook deliveries you also need a publicly reachable callback. Locally
that means a tunnel:

```bash
ngrok http 8080
```

then `GITHUB_WEBHOOK_CALLBACK_URL=https://<subdomain>.ngrok.io/api/webhooks/github`
and a matching `GITHUB_WEBHOOK_SECRET`.

### Live model

```bash
AI_MODE=llm
AI_API_KEY=<your key>
AI_MODEL=claude-sonnet-5
```

Pass it as an environment variable. Do not put it in a file that git can see -
`.env` is in `.gitignore`, and `.env.example` exists so that the *shape* of the
configuration can be committed without any of its values.

The findings do not change when you do this. The rule engine is the same code in
both modes; what changes is who writes the summary and the per-finding
explanations. That is why demo mode is a real demonstration rather than a mock:
[demo-mode.md](demo-mode.md).

---

## Troubleshooting

**Port 8080 is taken.** `SERVER_PORT=8081`, and update the Vite proxy in
`frontend/vite.config.ts` to match.

**Startup fails on `Could not resolve placeholder`.** A `${...}` inside an
annotation resolves from the Environment, not from a `@ConfigurationProperties`
default, so the key must exist somewhere. This is nearly always
`METRICS_ROLLUP_CRON` set to a five-field crontab value or removed from the YAML.

**The frontend shows "Network error" on every request.** The backend is not
running, or `VITE_API_BASE_URL` disagrees with where it is. Check
`GET /api/auth/providers` in a terminal first - it is public, so it needs no
token.

**Requests through Docker get 502.** nginx is up and the backend is not.
`docker compose ps` will show the backend unhealthy; `docker compose logs
backend` says why. A 502 here is the frontend container working correctly.

**CORS errors in the browser.** You are calling the API cross-origin. Either add
the browser's origin to `CORS_ALLOWED_ORIGINS`, or - better - use the relative
`/api` and let the proxy handle it.

**Every webhook delivery is rejected.** `GITHUB_WEBHOOK_SECRET` does not match
what GitHub was given, or is not set. `GET /api/webhooks/deliveries` as an admin
shows the rejections with their reason.

**The charts are empty on Team and Analytics.** Those read rolled-up
`developer_metrics` rows. With `devflow.demo.rollup: true` the seeder back-fills
twelve windows; without it, nothing exists until `MetricsRollupService` first
runs at 02:20.

**H2 console rejects the JDBC URL.** It must match `application-dev.yml`
character for character, including `DB_CLOSE_DELAY=-1`.

---

## Known gaps

Named here rather than discovered later.

- **No database migrations.** `prod` is configured for `ddl-auto: validate`,
  which is the right setting and means a Flyway or Liquibase baseline has to be
  written before a real deployment. See
  [Before the first production deploy](#before-the-first-production-deploy).
- **No `package-lock.json`.** So the frontend image uses `npm install` instead of
  `npm ci`, and `frontend-ci.yml` caches `~/.npm` keyed on `package.json` instead
  of using `setup-node`'s `cache: npm` (which hard-fails without a lockfile).
  Committing a lockfile fixes three things at once.
- **No frontend tests.** There is no Vitest or Playwright setup. The typecheck
  and the lint run in CI; behaviour is covered only by the smoke tests in
  `stack-ci.yml`, which do exercise the real login and a seeded-data read
  through the nginx proxy.
- **Four backend test classes.** The context-load test is broad but shallow. The
  rule engine has no unit tests of its own, which is the biggest single gap in
  the suite given that forty-four rules are the product.
- **The rollup is not backfilled on demand.** There is no "recompute history"
  endpoint; the seeder does it at startup and the scheduler does it nightly. A
  deployment that was down for a week has a week-shaped hole in its charts.
- **Webhook deliveries are stored indefinitely.** No retention policy on
  `webhook_events` or `audit_logs`. Both grow without bound.
