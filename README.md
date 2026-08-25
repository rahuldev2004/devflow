# DevFlow

**AI-Powered Developer Productivity & Code Review Platform**

DevFlow connects to a GitHub repository, watches its pull requests, and runs every
changed file through a static-analysis engine plus an AI reviewer. The result is a
dashboard that answers the questions a code review actually cares about: what is
risky in this PR, where is the security exposure, and is this codebase getting
better or worse over time.

```
Developer → GitHub PR → Webhook → DevFlow API → Analysis + AI Review → Dashboard
```

---

## Runs with zero setup

No Docker. No PostgreSQL. No Maven install. No API keys.

The default `dev` profile uses an in-memory H2 database, bundled GitHub fixtures,
and a rule-driven reviewer — so a fresh clone starts and has data in it: six
repositories, forty-two pull requests, a completed analysis for each, and twelve
weeks of rolled-up history.

### Option A — VS Code (recommended)

1. Open this folder in VS Code and accept the recommended extensions prompt.
2. Press **F5** and pick **DevFlow Backend (dev)**.
3. Open <http://localhost:8080/swagger-ui.html>.

### Option B — terminal

```bash
cd backend && ./mvnw spring-boot:run
```

`./mvnw` is a small shim: it execs a real `mvn` if one is on the PATH, and
otherwise finds a JDK already on the machine and installs Maven 3.9.9 into
`backend/.tools/` — checksum-verified, once. Nothing to install by hand.

### Frontend

```bash
cd frontend && npm install && npm run dev
```

Then open <http://localhost:5173>. The dev server proxies `/api` to :8080, so
there is one origin and CORS never enters the picture.

### Demo logins

| Email | Password | Role |
|---|---|---|
| `admin@devflow.dev` | `password123` | ADMIN |
| `dev@devflow.dev` | `password123` | DEVELOPER |
| `viewer@devflow.dev` | `password123` | VIEWER |

These are seeded fixtures in a database discarded at shutdown, and the login
screen prints them — but only when the backend reports both integrations mocked,
so the hint cannot appear in a live deployment.

### Or the whole stack in Docker

```bash
docker compose up --build
```

App on <http://localhost:3000>, API and Swagger on <http://localhost:8080>, real
Postgres and Redis, same seeded data. No `.env` needed — every variable has a
default and the defaults are demo mode.

---

## Demo mode vs live mode

Every external dependency sits behind an interface with two implementations,
selected by a property. Switching to the real thing is configuration, not a code
change.

| Property | Demo (default) | Live |
|---|---|---|
| `devflow.integrations.github` | `mock` — bundled JSON fixtures | `rest` — GitHub REST API v3 |
| `devflow.integrations.ai` | `heuristic` — rule-driven review text | `llm` — real model call |
| `devflow.jobs.queue` | `memory` — in-process worker | `redis` — Redis-backed queue |

The findings, line numbers, severities and scores are **identical** in both modes:
the rule engine is the same code either way, and only the prose changes. That is
the difference between a demo and a mockup — and it means a wrong number in demo
mode is a real bug. See [docs/demo-mode.md](docs/demo-mode.md).

Full variable list: [.env.example](.env.example).

---

## Documentation

| | |
|---|---|
| [docs/architecture.md](docs/architecture.md) | how it is put together, and why — layers, the pipeline, the data model, the frontend |
| [docs/api.md](docs/api.md) | all 43 endpoints, error shapes, and the two-layer authorisation model |
| [docs/deployment.md](docs/deployment.md) | the four ways to run it, every environment variable, going live, troubleshooting, known gaps |
| [docs/demo-mode.md](docs/demo-mode.md) | what gets seeded, what is real inside it, and what changes when you switch it off |

The API reference that cannot go stale is
<http://localhost:8080/swagger-ui.html>, generated from the code.

---

## Tech stack

**Backend** — Java 25, Spring Boot 3.5, Spring Security (stateless JWT), Spring
Data JPA, H2 / PostgreSQL, Redis, JavaParser (AST analysis), springdoc-openapi,
Lombok.

**Frontend** — React 19, TypeScript, Vite, Tailwind CSS v4, React Router 7,
TanStack Query 5, axios. **The charts are hand-written inline SVG** — six chart
types over a shared frame, no charting library, because a chart library is a large
dependency and a fixed set of opinions about axes and legends.

**Infrastructure** — Docker Compose, multi-stage Dockerfiles (both images run as a
non-root user), nginx, GitHub Actions.

---

## Project layout

```
devflow/
├── backend/                    Spring Boot API — 183 files, ~20,700 lines
│   ├── src/main/java/com/devflow/
│   │   ├── config/             security, CORS, OpenAPI, @ConfigurationProperties
│   │   ├── controller/         9 controllers, 43 endpoints
│   │   ├── service/            transactions, authorisation, orchestration
│   │   ├── analysis/           the engine: pipeline, RuleEngine, ScoreCalculator
│   │   │   └── rule/           44 rules — ast/ (JavaParser) and text/ catalogs
│   │   ├── ai/                 review services: heuristic + LLM
│   │   ├── integration/github/ GitHub client — mock + REST
│   │   ├── jobs/               analysis queue: in-memory + Redis
│   │   ├── audit/              @Audited, the aspect, the writer
│   │   ├── entity/             13 entities, 14 enums
│   │   ├── repository/         13 Spring Data repositories
│   │   ├── dto/                request/response shapes
│   │   ├── security/           JWT filter, user details, HMAC, SecretCipher
│   │   └── exception/          ApiException, GlobalExceptionHandler
│   ├── src/main/resources/
│   │   ├── application{,-dev,-postgres,-prod}.yml
│   │   └── mock-data/          fixtures + 9 sample files with planted defects
│   ├── src/test/java/          4 test classes
│   ├── Dockerfile              maven:3.9-temurin-21 → temurin-21-jre-alpine
│   ├── mvnw                    self-installing Maven shim
│   └── pom.xml
├── frontend/                   React + TypeScript — 64 files, ~12,700 lines
│   ├── src/
│   │   ├── pages/              17 pages, 17 routes
│   │   ├── components/         layout/, ui/, charts/ (hand-written SVG)
│   │   ├── auth/               AuthProvider, ProtectedRoute, RoleGate
│   │   ├── lib/                http, api, queryClient, format, scores, cn
│   │   └── types/api.ts        hand-written mirrors of the backend DTOs
│   ├── docker/                 nginx.conf, headers.conf (CSP), default.conf.template
│   └── Dockerfile              node:22-alpine → nginx:1.27-alpine, non-root
├── docs/
│   ├── architecture.md
│   ├── api.md
│   ├── deployment.md
│   └── demo-mode.md
├── .github/workflows/
│   ├── backend-ci.yml          mvnw verify on Java 25 + 21 compatibility, then the image boots
│   ├── frontend-ci.yml         lint, typecheck, build on Node 20 + 22, then nginx serves
│   └── stack-ci.yml            docker compose up, then log in through the proxy
├── .tools/yamlcheck.py         structural YAML check (no PyYAML on the box)
├── .vscode/                    launch/tasks/settings — F5 works out of the box
├── docker-compose.yml          postgres + redis + backend + frontend
└── .env.example
```

## Spring profiles

| Profile | Database | Queue | Use for |
|---|---|---|---|
| `dev` *(default)* | H2 in-memory | in-process | local development, demos |
| `postgres` | PostgreSQL + Redis | Redis | production-shaped local run |
| `prod` | from env, no defaults | Redis | deployment — fails fast if a secret is missing |

```bash
# production-shaped local run
docker compose up -d postgres redis
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=postgres
```

`prod` deliberately has no fallback for `JWT_SECRET`, `DB_URL` or
`GITHUB_WEBHOOK_SECRET`. A deployment that boots with a development secret is
worse than one that refuses to boot.

## Useful URLs

| URL | What |
|---|---|
| <http://localhost:8080/swagger-ui.html> | interactive API docs |
| <http://localhost:8080/v3/api-docs> | OpenAPI JSON |
| <http://localhost:8080/actuator/health> | health check |
| <http://localhost:8080/h2-console> | H2 console (`dev` only — see below) |
| <http://localhost:5173> | frontend dev server |
| <http://localhost:3000> | frontend under Docker Compose |

The H2 console needs the JDBC URL spelled exactly as `application-dev.yml` has it,
user `sa`, no password:

```
jdbc:h2:mem:devflow;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1
```

## Tests

```bash
cd backend && ./mvnw test
```

```bash
cd frontend && npm run lint && npm run typecheck
```

Four backend test classes: the context load — which binds every
`@ConfigurationProperties`, resolves every `@Value`, maps thirteen entities against
a real H2 schema and parses every hand-written JPQL query — plus the auth service,
the webhook signature verifier, and `MetricPeriod`'s window arithmetic. There is no
frontend test framework yet; see
[known gaps](docs/deployment.md#known-gaps) for that and the rest.

---

## Build status

All nine phases complete.

- [x] **Phase 1** — foundation: profiles, wrapper, VS Code run configs, security hardening
- [x] **Phase 2** — full domain model (13 tables, 14 enums)
- [x] **Phase 3** — GitHub integration (mock + REST)
- [x] **Phase 4** — webhooks and async analysis jobs
- [x] **Phase 5** — static-analysis engine (44 rules, 12 CWE references)
- [x] **Phase 6** — AI review service (heuristic + LLM)
- [x] **Phase 7** — analytics, RBAC, rate limiting, audit log
- [x] **Phase 8** — React frontend (17 pages, hand-built SVG charts)
- [x] **Phase 9** — demo data, tests, Docker, CI/CD, docs

## License

MIT
