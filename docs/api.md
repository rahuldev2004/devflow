# API reference

Forty-three endpoints across nine controllers. Everything under `/api` except the
Actuator health endpoint.

The live document is better than this page: start the backend and open
**http://localhost:8080/swagger-ui.html**, which is generated from the code and
therefore cannot go stale. This page is the map - what exists, what it is for, and
the parts that surprise people.

For how to authenticate, see [Authentication](#authentication) below. For running
it, [deployment.md](deployment.md).

---

## Conventions

**Base URL.** `http://localhost:8080` in development. Through the Docker frontend,
`http://localhost:3000/api/...` - nginx proxies `/api` to the backend, so the
browser only ever talks to one origin.

**Authentication.** `Authorization: Bearer <jwt>` on everything except the public
paths listed below.

**Identifiers are UUIDs.** Every `{id}` is a UUID. A malformed one is a 400, not
a 404.

**Nulls are absent.** `spring.jackson.default-property-inclusion: non_null`, so a
field with no value is missing from the response rather than present as `null`.
This is why every nullable field is optional in the frontend's `types/api.ts`. A
`boolean` primitive is always present, including when `false`.

**Pagination** is Spring Data's `Page`, always with `page` (0-based) and `size`
(default 20) query parameters:

```json
{
  "content": [],
  "totalElements": 137,
  "totalPages": 7,
  "number": 0,
  "size": 20,
  "first": true,
  "last": false,
  "empty": false
}
```

Two endpoints deliberately return a **bare JSON array** instead:
`GET /api/repositories` and `GET /api/repositories/connectable`. Both are bounded
by how many repositories an organisation has, and paginating a list of six is
ceremony.

**Errors** all come from `GlobalExceptionHandler` in one shape:

```json
{
  "timestamp": "2026-02-11T09:31:44.128Z",
  "status": 404,
  "error": "Not Found",
  "message": "No repository with id 3f1c…",
  "path": "/api/repositories/3f1c…"
}
```

Validation failures add a `fieldErrors` object of field name to message. Boot's
own error attributes are switched off, so a stack trace never reaches a client.

| Status | When |
|---|---|
| 400 | validation failed, or a query parameter will not parse |
| 401 | no token, an expired token, or a bad one |
| 403 | authenticated, but not allowed - wrong role, or not a member of the repository |
| 404 | no such row, **or** a row belonging to another organisation (see below) |
| 409 | a conflict - a duplicate email, a repository already connected |
| 429 | rate limited. Carries `Retry-After` |
| 500 | a bug. Logged with a correlation id; the response says nothing more |

**404 rather than 403 for another organisation's data** is a deliberate choice: a
403 confirms the row exists, which is an information leak in an endpoint whose
whole job is to hide it.

---

## Authentication

### `POST /api/auth/register`

Public. Creates a user and returns a token. Audited.

```json
{
  "name": "Priya Sharma",
  "email": "priya@example.com",
  "password": "at-least-eight-characters"
}
```

→ **201** with an `AuthResponse` - the same shape login returns, so registering
signs you in rather than bouncing you to the login screen. A duplicate email is a
**409**.

### `POST /api/auth/login`

Public. Audited - **including failures**, which is the point of auditing it.

```json
{ "email": "admin@devflow.dev", "password": "password123" }
```

→ **200**

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9…",
  "tokenType": "Bearer",
  "user": {
    "id": "…", "name": "Priya Sharma", "email": "admin@devflow.dev",
    "role": "ADMIN", "organizationId": "…", "organizationName": "DevFlow Demo"
  }
}
```

Wrong credentials are **401 with the same message** for an unknown email and a
wrong password. Distinguishing them tells an attacker which half to keep.

### `POST /api/auth/oauth/exchange`

Public. Audited. Trades the single-use code from the OAuth redirect for a real
token.

```json
{ "code": "b7f2…" }
```

→ **200** with an `AuthResponse`, identical to login.

The flow: `GET /oauth2/authorization/github` → GitHub → the backend's callback →
a redirect to `OAUTH2_FRONTEND_REDIRECT_URI?code=…` → the frontend POSTs here.
The code expires in **60 seconds** and works once. The JWT is never in a URL,
because a URL ends up in browser history, in server logs, and in a `Referer`
header on the next request.

### `GET /api/auth/providers`

Public, and the endpoint the login page asks first. This is how the frontend knows
what mode the backend is in - it never guesses from its own build-time
configuration.

```json
{
  "githubOAuthEnabled": false,
  "liveGitHub": false,
  "liveAi": false
}
```

`githubAuthorizeUrl` is present only when OAuth is configured. When `liveGitHub`
and `liveAi` are both false, the login screen shows the demo credentials hint -
which is why that hint cannot appear in a live deployment even by accident.

### `GET /api/auth/me`

Authenticated. The current user, re-read from the database rather than decoded
from the token, so a role change takes effect without a new login.

---

## Repositories

`/api/repositories`

| Method | Path | Notes |
|---|---|---|
| GET | `/` | connected repositories. **Bare array.** |
| GET | `/connectable` | what the GitHub account exposes that is not connected yet |
| POST | `/connect` | connect one. 201 |
| GET | `/{id}` | one repository, with its aggregate scores |
| GET | `/{id}/members` | who can see it, and with what role |
| PATCH | `/{id}/settings` | pause or resume analysis |
| POST | `/{id}/sync` | re-read metadata and pull requests from GitHub |
| POST | `/{id}/webhook` | register the webhook with GitHub |
| DELETE | `/{id}/webhook` | remove it |
| DELETE | `/{id}` | disconnect - a soft delete, see below |

`POST /connect`:

```json
{ "fullName": "owner/repo", "createWebhook": true, "syncPullRequests": true }
```

Only `fullName` is required; the two booleans default to true. Connecting an
already-connected repository is a **409**, not a duplicate row, and whoever
connects it becomes an `OWNER` member - including on a reconnect, where somebody
else may have set it up originally.

The webhook and the initial sync are both best-effort on purpose: if either
fails, the repository stays connected and the failure is reported, because a
half-connected repository nobody can retry is worse than a connected one with no
webhook yet.

`PATCH /{id}/settings` takes exactly one field, and only changes what is present:

```json
{ "analysisEnabled": false }
```

Boxed `Boolean`, not `boolean` - so a request that omits it means "leave it
alone" rather than "disable analysis".

`DELETE /{id}` is a **disconnect, not a purge**. It removes the GitHub webhook,
sets `active` and `analysisEnabled` to false, and leaves every pull request,
review and finding in place. Reviews are the history of what the tool found; a
disconnect is an operational decision and should not destroy it. Reconnecting the
same `fullName` picks the existing row back up with its history intact.

`POST /{id}/webhook` is the one endpoint whose failure is worth reading carefully.
In demo mode it records a webhook that GitHub knows nothing about, which is
correct for a demo and useless for real deliveries; in live mode it needs a token
with `admin:repo_hook` and a publicly reachable `GITHUB_WEBHOOK_CALLBACK_URL`.

---

## Pull requests

`/api/pull-requests`

| Method | Path | Query |
|---|---|---|
| GET | `/` | `repositoryId`, `state`, `page`, `size` |
| GET | `/{id}` | |
| GET | `/lookup` | `repositoryId` **and** `number` - both required |
| GET | `/{id}/files` | the changed files, without their patches |
| GET | `/{id}/files/{fileId}` | one file **with** its patch |
| POST | `/{id}/sync` | re-read this PR from GitHub |
| POST | `/{id}/analyze` | queue an analysis. **202** |

`state` is `OPEN`, `CLOSED`, `MERGED` or `DRAFT`.

`/lookup` exists because GitHub PR numbers are what humans have: they are unique
per repository, not globally, which is why it needs both parameters.

The **files split** is not accidental. A pull request touching forty files carries
forty patches, and the list view needs none of them - so the list returns
metadata (path, status, additions, deletions) and the patch arrives only when a
file is opened.

`POST /{id}/analyze` returns **202 Accepted** and a job id. The analysis has not
happened yet; poll `GET /api/reviews/pull-requests/{id}/latest` for the result. A
synchronous response here would mean holding an HTTP connection open for the
length of a rule run.

---

## Reviews and findings

`/api/reviews`

| Method | Path | Query |
|---|---|---|
| GET | `/` | `repositoryId`, `page`, `size` |
| GET | `/{id}` | |
| GET | `/{id}/findings` | `category`, `severity`, `page`, `size` |
| GET | `/{id}/security-findings` | |
| GET | `/pull-requests/{id}/latest` | the most recent review of a PR |
| GET | `/pull-requests/{id}` | every review of a PR, newest first |
| GET | `/findings/{id}` | one finding, with its rule metadata and code snippet |
| PATCH | `/findings/{id}` | change its status |

A review carries `status` (`AnalysisStatus`: `PENDING`, `IN_PROGRESS`,
`COMPLETED`, `FAILED`, `SKIPPED`), the five scores, counts by severity, and the AI
summary when there is one. `SKIPPED` is not a failure - it is what a pull request
with no analysable files gets, and it exists so that "nothing to review" is
distinguishable from "the run broke".

`GET /pull-requests/{id}/latest` is what the frontend polls after triggering an
analysis. It **404s until the first review exists**, which is a meaningful answer
and not an error state to hide - a PR that has never been analysed has no latest
review.

`PATCH /findings/{id}` takes exactly one field:

```json
{ "status": "FALSE_POSITIVE" }
```

`FindingStatus` is `OPEN`, `ACKNOWLEDGED`, `RESOLVED` or `FALSE_POSITIVE`, and
`OPEN` is accepted so a decision can be reversed. The status is the **only**
editable field on a finding: its text, severity and location are the analyser's
output, and letting a user rewrite what was found defeats the point of recording
it. The transition is audited, because "who decided this credential finding was
fine" is a question that gets asked after the fact.

`FALSE_POSITIVE` is the one that earns its keep. Heuristics are wrong sometimes,
and a tool with no way to say so gets ignored wholesale instead of corrected.

---

## Security findings

`/api/security-findings`. Separate from review findings because a security finding
outlives the review that produced it: it stays open across pull requests until
somebody closes it.

| Method | Path | Query |
|---|---|---|
| GET | `/` | `repositoryId`, `severity`, `status`, `vulnerabilityType`, `page`, `size` |
| GET | `/summary` | counts by severity and by type, for the dashboard |
| GET | `/vulnerability-types` | the distinct types present, for the filter dropdown |

`/vulnerability-types` returns what is actually in the data rather than every
value the enum can hold - a filter offering twelve options that all yield nothing
is worse than four that work.

A finding carries `cweId` when the rule that produced it names one (`"CWE-798"`).
The frontend turns that into a MITRE link only after matching `/^CWE-(\d+)$/`.

---

## Analytics

`/api/analytics`

| Method | Path | Query |
|---|---|---|
| GET | `/overview` | the dashboard: totals, trend, recent activity |
| GET | `/repositories/{id}` | one repository's history and hot files |
| GET | `/developers/{id}` | `period` - `DAILY`, `WEEKLY` or `MONTHLY` |
| GET | `/team` | `period`, same values |

`period` defaults to `WEEKLY`. The developer and team endpoints read the
rolled-up `developer_metrics` rows, so a brand-new deployment returns empty
series until `MetricsRollupService` has run once - which is why the seeder
back-fills twelve windows of history rather than leaving the charts blank.

---

## Webhooks

`/api/webhooks`

| Method | Path | Auth |
|---|---|---|
| POST | `/github` | **public** - HMAC, not JWT |
| GET | `/deliveries` | **ADMIN**. Query: `status`, `page`, `size` |
| GET | `/queue` | **ADMIN**. Queue depth and worker state |

`POST /github` expects GitHub's headers - `X-GitHub-Event`,
`X-GitHub-Delivery`, `X-Hub-Signature-256` - verifies the signature against
`GITHUB_WEBHOOK_SECRET` with a constant-time comparison, records the delivery,
enqueues the work, and returns **202** without waiting for the analysis.

With no secret configured it rejects **everything**. That is the intended
behaviour, not a bug to work around: a receiver that accepts unsigned payloads
lets anyone queue analysis jobs against any repository.

`/deliveries` is admin-only because it stores raw payloads, and a payload is
whatever GitHub sent.

---

## Audit log

`/api/admin/audit-logs`. **ADMIN only**, both endpoints.

| Method | Path | Query |
|---|---|---|
| GET | `/` | `action`, `userId`, `since`, `page`, `size` |
| GET | `/actions` | the distinct actions present, for the filter |

`since` is an ISO-8601 instant (`2026-02-01T00:00:00Z`). A row carries the actor's
email even when there is no user row behind it - a failed login records the
*claimed* email with a null user id, which keeps a claim distinguishable from a
verified identity.

---

## Demo

`POST /api/demo/simulate-webhook`. `ADMIN` or `DEVELOPER`. Audited as
`WEBHOOK_SIMULATED`.

Only registered when `devflow.demo.enabled` is true, so in a production
deployment it does not exist - not "is disabled", **does not exist**.

```json
{ "repositoryFullName": "acme-corp/payments-api", "pullRequestNumber": 42, "action": "opened" }
```

`action` defaults to `"synchronize"`. `pullRequestNumber` must be at least 1.

→ **202**, with a `detail` string describing what the queue did.

It builds a payload in GitHub's shape, **signs it with the configured webhook
secret**, and feeds it through the same `WebhookService.receive` a real delivery
goes through. Signing rather than bypassing is the whole design: an endpoint that
skipped verification would be a way to make DevFlow analyse arbitrary
repositories, and it would mean the signature check was first exercised by the
first real delivery in production.

The UI for it is on the **Settings** page ("Simulate a delivery"), not the
dashboard, and the section is not rendered at all for a `VIEWER`. It is the reason
demo mode can demonstrate the asynchronous pipeline rather than describe it. See
[demo-mode.md](demo-mode.md).

---

## Health

`GET /actuator/health` - public, and the only Actuator endpoint exposed.

```json
{ "status": "UP" }
```

Details are off by default. Docker Compose and both CI workflows wait on this
before doing anything else. It is **not** proxied through the frontend origin: a
public health endpoint that reports database connectivity is reconnaissance, and
`stack-ci.yml` has an assertion that keeps it unproxied.

---

## Authorisation

Two independent layers, and every write passes through both. Confusing them is
the most common way to misread this API.

### Layer 1 - the account role, checked at the controller

`Role` on the user row: `ADMIN`, `DEVELOPER`, `VIEWER`. Enforced with
`@PreAuthorize`, which is the coarse gate - it decides what *kind* of request you
may make at all, before anything looks at which repository it names.

| `@PreAuthorize` | Where |
|---|---|
| `hasAnyRole('ADMIN','DEVELOPER')` | every write on `RepositoryController` - `/connectable`, `POST /connect`, `PATCH /{id}/settings`, `POST /{id}/sync`, both `/{id}/webhook` methods, `DELETE /{id}` |
| `hasAnyRole('ADMIN','DEVELOPER')` | `POST /pull-requests/{id}/sync`, `POST /pull-requests/{id}/analyze` |
| `hasAnyRole('ADMIN','DEVELOPER')` | `PATCH /reviews/findings/{id}` |
| `hasAnyRole('ADMIN','DEVELOPER')` | `POST /demo/simulate-webhook` |
| `hasRole('ADMIN')` | `GET /webhooks/deliveries`, `GET /webhooks/queue` |
| `hasRole('ADMIN')` | the whole of `AuditLogController` - on the class, so it covers anything added later |
| *none* | `AnalyticsController` and `SecurityFindingController` - every role reads; which rows they see is decided by layer 2 |

So a `VIEWER` reads everything they are a member of and writes nothing, and that
is settled before any repository is looked up.

### Layer 2 - the repository role, checked in the service

`MemberRole` on the `repository_members` row: `OWNER`, `MAINTAINER`,
`CONTRIBUTOR`, `VIEWER`. Every repository-scoped endpoint funnels through one of
two helpers in `RepositoryService`:

| Helper | Grants access when |
|---|---|
| `requireReadAccess` | the caller is an `ADMIN` in the repository's organisation, **or** has any `repository_members` row for it |
| `requireWriteAccess` | readable, **and** the caller is an `ADMIN` **or** their member role is `OWNER` or `MAINTAINER` (`MemberRole.canWrite()`) |

`PullRequestService` and `CodeReviewService` call the same two helpers rather than
writing their own, which is the only reason "who may analyse this pull request"
has one answer instead of three.

### The two layers together

| | reads | analyse / sync / settings / disconnect |
|---|:-:|:-:|
| `ADMIN` (same organisation) | every repository | every repository |
| `DEVELOPER`, member `OWNER`/`MAINTAINER` | that repository | that repository |
| `DEVELOPER`, member `CONTRIBUTOR`/`VIEWER` | that repository | — (403 from layer 2) |
| `VIEWER` account, any membership | that repository | — (403 from layer 1) |
| non-member | — | — (404) |

A `CONTRIBUTOR` reads but does not write. That is deliberate: triggering an
analysis costs GitHub API quota and CPU, and in live mode writes a comment onto
somebody's pull request.

`POST /api/repositories/connect` is the interesting exception. Layer 1 requires
`ADMIN` or `DEVELOPER`; layer 2 cannot apply, because the repository does not
exist yet. Whoever connects it becomes its `OWNER`. Requiring an administrator to
connect the first repository would make the product unusable for the developer who
just signed up.

Note which status each layer produces: **layer 1 gives 403**, because the role is
not in question and hiding it reveals nothing. **Layer 2 gives 404 for a
repository the caller cannot read, and 403 for one they can read but may not
change** - the 403 is safe there precisely because they already know the row
exists.

Two more consequences worth knowing:

- An `ADMIN`'s repository list comes from the organisation, not from membership
  rows - `visibleRepositories()` branches on the role - so an administrator does
  not have to add themselves to six repositories to see the dashboard.
- An **inactive** (disconnected) repository is invisible to everyone except an
  `ADMIN`, who can still reach it. That is what makes a disconnect reversible.

The frontend mirrors these rules in `RoleGate` to hide buttons that would fail.
That is a courtesy, not a control: a hidden button is not an absent endpoint, and
the server-side checks are the ones that matter.

---

## Rate limits

On by default - `RATE_LIMIT_ENABLED=false` to turn it off.

| Scope | Default |
|---|---|
| `/api/**` | 120 requests per client per minute |
| `/api/auth/**` | 10 per client per minute |

Over the limit is **429** with `Retry-After` in seconds. The client is the remote
address unless `RATE_LIMIT_TRUST_FORWARDED_FOR=true`, which should only be set
behind a proxy that overwrites `X-Forwarded-For` - trusting a header the client
controls converts a per-client limit into no limit at all.

The limiter tracks at most `max-tracked-clients` (10,000) addresses. Past that,
new clients pass **unlimited** rather than being refused: an attacker chooses how
many source addresses there are, so the alternative is a memory-exhaustion bug
wearing a security feature's clothes, and locking out real users while it fills.
