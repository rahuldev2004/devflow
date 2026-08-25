import { useState } from 'react';
import type { ReactNode } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';

import { useAuth } from '../auth/useAuth';
import { Badge, RoleBadge, WebhookStatusBadge } from '../components/ui/Badge';
import { Button } from '../components/ui/Button';
import {
  Card,
  CardBody,
  CardBodyFlush,
  CardHeader,
  SectionHeading,
} from '../components/ui/Card';
import { InlineCode } from '../components/ui/Code';
import { Field, FilterSelect, FormError, Input, Select } from '../components/ui/Field';
import { Pagination } from '../components/ui/Pagination';
import { EmptyState, QueryState, SkeletonRows } from '../components/ui/States';
import { TBody, TD, TH, THead, TR, Table, TableEmpty } from '../components/ui/Table';
import { useToast } from '../components/ui/useToast';
import { authApi, demoApi, repositoriesApi, webhooksApi } from '../lib/api';
import type { WebhookDeliveryParams } from '../lib/api';
import { DASH, formatCompactNumber, formatDateTime, formatRelative, humanizeEnum } from '../lib/format';
import { qk, queryClient } from '../lib/queryClient';
import { FAILURE_TONE, NEUTRAL_TONE, SUCCESS_TONE } from '../lib/scores';
import {
  WEBHOOK_EVENT_STATUSES,
  type AuthProvidersResponse,
  type DiagnosticMap,
  type WebhookEventResponse,
  type WebhookEventStatus,
} from '../types/api';

/**
 * Settings: what this deployment is wired to, and what it will let you do about it.
 *
 * Not a preferences screen. There is nothing here to save - no endpoint on the API
 * changes a user, a threshold or an organisation - so a page of inputs would be a page
 * of controls that quietly discard what you type. What it answers instead is the pair
 * of questions a reader actually arrives with when a review comes back looking wrong:
 * is this talking to the real GitHub and the real model, and did the last delivery
 * even arrive.
 *
 * Filed under Administration in the sidebar but deliberately not ADMIN-gated, unlike
 * the audit log. The account block and the integration status are things every role
 * needs to see; the sections that read the queue or push a delivery through it are
 * gated one at a time, so a VIEWER gets a shorter page rather than a wall of disabled
 * buttons explaining what they are not allowed to press.
 */
export function Settings() {
  const { isAdmin, canWrite } = useAuth();

  return (
    <div className="space-y-5">
      <SectionHeading title="Settings" subtitle="How this deployment is wired up" />

      <Account />
      <Integrations />
      {isAdmin ? <Queue /> : null}
      {canWrite ? <Simulate /> : null}
      {isAdmin ? <Deliveries /> : null}
    </div>
  );
}

/* --- Your account -------------------------------------------------------- */

/**
 * Who the API thinks you are.
 *
 * Read-only, and it says so. `PATCH /auth/me` does not exist - the only writes on the
 * auth resource are register, login and the OAuth exchange - so the alternative to
 * this list is a form with a Save button that could not save. Stating the absence is
 * shorter than implementing a lie.
 *
 * Straight from the session rather than a fresh `authApi.me()`. The provider already
 * validated this token against that endpoint on load; asking again would show the same
 * row after a spinner.
 */
function Account() {
  const { user } = useAuth();

  // Settings sits behind ProtectedRoute, so this cannot happen. Returning null rather
  // than asserting non-null keeps the impossible case from becoming a blank crash.
  if (!user) {
    return null;
  }

  return (
    <Card>
      <CardHeader title="Your account" subtitle="Held by the API. Not editable here." />
      <CardBody>
        <dl className="grid gap-x-8 gap-y-3 sm:grid-cols-2">
          <Row label="Name">{user.name}</Row>
          <Row label="Email">{user.email}</Row>
          <Row label="Role">
            <RoleBadge role={user.role} />
          </Row>
          <Row label="GitHub">
            {user.githubUsername ? (
              // Not a link to github.com/<name>. The value arrived from the provider
              // and reaches an href unvalidated, which is the same mistake the CWE
              // link on the security page exists to avoid.
              <span className="font-mono text-xs">{user.githubUsername}</span>
            ) : (
              <span className="text-ink-3">Not linked</span>
            )}
          </Row>
        </dl>
      </CardBody>
    </Card>
  );
}

/** One `<dt>`/`<dd>` pair. A definition list, because that is what a label and a value are. */
function Row({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-ink-3">{label}</dt>
      <dd className="mt-1 truncate text-sm text-ink">{children}</dd>
    </div>
  );
}

/* --- Integrations -------------------------------------------------------- */

/**
 * Whether the two outside services are real.
 *
 * The most important block on the page, because every number downstream depends on the
 * answer. A quality score computed from a deterministic mock analyzer is a real score
 * over synthetic input, and a reader who mistakes one for the other will take a
 * fabricated finding to a standup.
 *
 * `/auth/providers` is public and the login screen already reads it, so this is a cache
 * hit on arrival rather than a third request.
 */
function Integrations() {
  const providers = useQuery({ queryKey: qk.auth.providers(), queryFn: authApi.providers });

  return (
    <Card>
      <CardHeader
        title="Integrations"
        subtitle="Which implementation is behind each outside service"
      />
      <CardBody>
        <QueryState query={providers} skeleton={<SkeletonRows rows={3} />}>
          {(data) => (
            <div className="space-y-3">
              <Integration
                name="GitHub"
                live={data.liveGitHub}
                liveDetail="Repositories, pull requests and diffs come from the GitHub API."
                mockDetail="Repositories, pull requests and diffs are generated locally. Nothing leaves this machine."
              />
              <Integration
                name="AI review"
                live={data.liveAi}
                liveDetail="Findings are explained by the configured model."
                mockDetail="Findings come from the rule catalog, with explanations written from templates. The analyzer itself is the real one either way."
              />
              <SignIn data={data} />

              {data.liveGitHub && data.liveAi ? null : <HowToGoLive data={data} />}
            </div>
          )}
        </QueryState>
      </CardBody>
    </Card>
  );
}

/**
 * One service, and which half of it is running.
 *
 * Mocked is blue and live is green, and neither is red. Mock mode is this build's
 * default rather than a fault - the whole thing is meant to run with no credentials at
 * all - and a red badge on the intended configuration trains the reader to ignore red.
 */
function Integration({
  name,
  live,
  liveDetail,
  mockDetail,
}: {
  name: string;
  live: boolean;
  liveDetail: string;
  mockDetail: string;
}) {
  return (
    <div className="flex flex-wrap items-start justify-between gap-x-4 gap-y-1.5 rounded-lg border border-line bg-surface px-3 py-2.5">
      <div className="min-w-0">
        <p className="text-sm font-medium text-ink">{name}</p>
        <p className="mt-0.5 text-xs leading-relaxed text-ink-3">{live ? liveDetail : mockDetail}</p>
      </div>
      <Badge tone={live ? SUCCESS_TONE : NEUTRAL_TONE}>{live ? 'Live' : 'Mocked'}</Badge>
    </div>
  );
}

/**
 * Whether the GitHub button on the login screen does anything.
 *
 * Its own row rather than part of the GitHub one, because the two are independently
 * configured: the client id and secret that make sign-in work are not the token the
 * API client uses, and a deployment can have either without the other.
 */
function SignIn({ data }: { data: AuthProvidersResponse }) {
  return (
    <div className="flex flex-wrap items-start justify-between gap-x-4 gap-y-1.5 rounded-lg border border-line bg-surface px-3 py-2.5">
      <div className="min-w-0">
        <p className="text-sm font-medium text-ink">GitHub sign-in</p>
        <p className="mt-0.5 text-xs leading-relaxed text-ink-3">
          {data.githubOAuthEnabled
            ? 'The login screen offers GitHub as well as a password.'
            : 'Email and password only. The GitHub button is hidden rather than shown broken.'}
        </p>
      </div>
      <Badge tone={data.githubOAuthEnabled ? SUCCESS_TONE : NEUTRAL_TONE}>
        {data.githubOAuthEnabled ? 'Enabled' : 'Off'}
      </Badge>
    </div>
  );
}

/**
 * How to swap a mock for the real thing.
 *
 * Variable names only. Printing the current value of a secret - even masked, even four
 * characters of it - puts it in a screenshot, and the whole point of the switch being
 * configuration is that the page never has to hold the credential to describe it.
 *
 * Only rendered while something is still mocked. On a fully live deployment this is
 * instructions for a thing already done.
 */
function HowToGoLive({ data }: { data: AuthProvidersResponse }) {
  return (
    <p className="text-xs leading-relaxed text-ink-3">
      Each switch is configuration, not code: set{' '}
      {data.liveGitHub ? null : (
        <>
          <InlineCode>GITHUB_TOKEN</InlineCode>{' '}
        </>
      )}
      {data.liveAi ? null : (
        <>
          <InlineCode>ANTHROPIC_API_KEY</InlineCode>{' '}
        </>
      )}
      in the backend environment and restart. Nothing recompiles, and no value is ever
      read back here {DASH} a settings page that could show you a secret is a settings
      page that can leak one.
    </p>
  );
}

/* --- The queue ----------------------------------------------------------- */

/**
 * Queue depth and which worker is installed. ADMIN only, as the endpoint is.
 *
 * `GET /webhooks/queue` answers with an open map rather than a DTO - the controller says
 * so, and it is the right call for diagnostics whose fields should be free to change.
 * The cost is that the page cannot trust any of it, so every field is read through a
 * narrowing helper and a shape it does not recognise renders as a dash instead of
 * `undefined` or a crash.
 */
function Queue() {
  const queue = useQuery({ queryKey: qk.webhooks.queue(), queryFn: webhooksApi.queue });

  return (
    <Card>
      <CardHeader
        title="Analysis queue"
        subtitle="Where a delivery goes after it is verified"
        actions={
          <Button
            size="sm"
            variant="ghost"
            loading={queue.isFetching}
            onClick={() => void queue.refetch()}
          >
            Refresh
          </Button>
        }
      />
      <CardBody>
        <QueryState query={queue} skeleton={<SkeletonRows rows={2} />}>
          {(data) => {
            const pending = readNumber(data, 'pending');
            const installed = readBoolean(data, 'analysisPipelineInstalled');

            return (
              <dl className="grid gap-x-8 gap-y-3 sm:grid-cols-3">
                <Row label="Implementation">
                  <span className="font-mono text-xs">
                    {readString(data, 'implementation') ?? DASH}
                  </span>
                </Row>
                <Row label="Waiting">
                  {/* Not coloured by depth. A backlog is only bad relative to how fast
                      the worker drains it, and this page has no throughput figure to
                      compare against - an amber "7" would be a guess wearing a verdict. */}
                  <span className="tabular-nums">
                    {pending == null ? DASH : formatCompactNumber(pending)}
                  </span>
                </Row>
                <Row label="Analyzer">
                  {installed == null ? (
                    DASH
                  ) : (
                    <Badge tone={installed ? SUCCESS_TONE : NEUTRAL_TONE}>
                      {installed ? 'Installed' : 'Not installed'}
                    </Badge>
                  )}
                </Row>
              </dl>
            );
          }}
        </QueryState>
      </CardBody>
    </Card>
  );
}

/* --- Simulate a delivery -------------------------------------------------- */

const ACTIONS = ['synchronize', 'opened', 'reopened'] as const;

/**
 * Pushes a signed synthetic delivery through the real webhook path.
 *
 * The one button on this page that changes anything, and it exists because the flow it
 * exercises is otherwise unreachable on a laptop: a real delivery needs a public URL,
 * which means a tunnel and a registered OAuth app to watch a queue move.
 *
 * The backend signs the payload with the configured secret and verifies it like any
 * other delivery rather than bypassing the check - so this also happens to be the only
 * thing that exercises signature verification before the first real delivery lands.
 * Nothing about that is visible here, which is the point.
 *
 * ADMIN or DEVELOPER, matching `DemoController`. The section is not rendered at all for
 * a VIEWER.
 */
function Simulate() {
  const toast = useToast();
  const repositories = useQuery({ queryKey: qk.repositories.list(), queryFn: repositoriesApi.list });
  const list = repositories.data ?? [];

  const [fullName, setFullName] = useState('');
  const [number, setNumber] = useState('1');
  const [action, setAction] = useState<string>(ACTIONS[0]);

  // The first repository, once the list arrives. Not a `useEffect` - deriving the
  // effective value is the same result without a second render, and without the window
  // where the select shows a blank option that is not in its own option list.
  const selected = fullName || list[0]?.fullName || '';
  const parsed = Number.parseInt(number, 10);
  // Mirrors `@Min(1)` on the request. The field is a Java `int`, so an empty box would
  // arrive as 0 and come back a 400 - checking here turns that into a disabled button.
  const validNumber = Number.isInteger(parsed) && parsed >= 1;

  const simulate = useMutation({
    mutationFn: () =>
      demoApi.simulateWebhook({
        repositoryFullName: selected,
        pullRequestNumber: parsed,
        action,
      }),
    onSuccess: async (result) => {
      toast.success(
        'Delivery accepted',
        // The endpoint answers 202 and the analysis happens on a worker thread, so
        // "accepted" is the honest word. `detail` carries whatever the queue said.
        readString(result, 'detail') ?? 'Queued for analysis.',
      );
      await queryClient.invalidateQueries({ queryKey: qk.webhooks.all });
    },
    onError: (error) => toast.error(error, 'Could not simulate that delivery'),
  });

  return (
    <Card>
      <CardHeader
        title="Simulate a delivery"
        subtitle="Feeds a signed payload through the same path GitHub's deliveries take"
      />
      <CardBody className="space-y-4">
        <FormError error={simulate.error} />

        {list.length === 0 ? (
          <EmptyState
            title="No repositories connected"
            description="A simulated delivery names a repository DevFlow already knows about. Connect one first."
          />
        ) : (
          <>
            <div className="grid gap-3 sm:grid-cols-3">
              <Field label="Repository">
                {(props) => (
                  <Select
                    {...props}
                    value={selected}
                    onChange={(event) => setFullName(event.target.value)}
                  >
                    {list.map((repository) => (
                      <option key={repository.id} value={repository.fullName}>
                        {repository.fullName}
                      </option>
                    ))}
                  </Select>
                )}
              </Field>

              <Field
                label="Pull request number"
                hint="Must already exist on that repository"
                error={validNumber ? undefined : 'A positive number.'}
              >
                {(props) => (
                  <Input
                    {...props}
                    type="number"
                    min={1}
                    step={1}
                    inputMode="numeric"
                    value={number}
                    onChange={(event) => setNumber(event.target.value)}
                  />
                )}
              </Field>

              <Field label="Action" hint="What GitHub would have called it">
                {(props) => (
                  <Select {...props} value={action} onChange={(event) => setAction(event.target.value)}>
                    {ACTIONS.map((option) => (
                      <option key={option} value={option}>
                        {option}
                      </option>
                    ))}
                  </Select>
                )}
              </Field>
            </div>

            <div className="flex flex-wrap items-center gap-3">
              <Button
                variant="primary"
                loading={simulate.isPending}
                disabled={!validNumber || !selected}
                onClick={() => simulate.mutate()}
              >
                Send delivery
              </Button>
              <p className="text-xs text-ink-3">
                Answers immediately; the analysis runs on a worker. Watch the deliveries
                below.
              </p>
            </div>
          </>
        )}
      </CardBody>
    </Card>
  );
}

/* --- Deliveries ---------------------------------------------------------- */

const PAGE_SIZE = 10;

/**
 * The delivery log, newest first. ADMIN only, as the endpoint is.
 *
 * Under settings rather than on its own route because it is read for one reason - a
 * review did not appear and somebody wants to know whether the delivery arrived - and
 * that question is asked from here, next to the button that makes one.
 *
 * `signatureValid` is a column of its own even though a bad signature always shows as
 * REJECTED. The two are different facts: a status describes what DevFlow did, and this
 * describes what arrived. A delivery that failed verification is somebody sending us
 * something we could not verify, which is worth seeing without decoding a status name.
 */
function Deliveries() {
  const [status, setStatus] = useState<WebhookEventStatus | undefined>();
  const [page, setPage] = useState(0);

  const params: WebhookDeliveryParams = { status, page, size: PAGE_SIZE };
  const deliveries = useQuery({
    queryKey: qk.webhooks.deliveries(params),
    queryFn: () => webhooksApi.deliveries(params),
  });

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <SectionHeading title="Deliveries" subtitle="Newest first" />
        <FilterSelect
          label="Status"
          allLabel="All statuses"
          value={status}
          onChange={(value) => {
            setStatus(value);
            setPage(0);
          }}
          options={WEBHOOK_EVENT_STATUSES}
          format={humanizeEnum}
        />
      </div>

      <Card>
        <CardBodyFlush>
          <QueryState query={deliveries} skeleton={<SkeletonRows rows={6} className="p-4" />}>
            {(result) => (
              <Table>
                <THead>
                  <TR>
                    <TH>Event</TH>
                    <TH>Repository</TH>
                    <TH>Signature</TH>
                    <TH>Status</TH>
                    <TH align="right">Attempts</TH>
                    <TH align="right">Received</TH>
                  </TR>
                </THead>
                <TBody>
                  {result.content.length === 0 ? (
                    <TableEmpty colSpan={6}>
                      {status
                        ? 'No deliveries with that status.'
                        : 'Nothing delivered yet. Simulate one above, or point a GitHub webhook at this deployment.'}
                    </TableEmpty>
                  ) : (
                    result.content.map((event) => <DeliveryRow key={event.id} event={event} />)
                  )}
                </TBody>
              </Table>
            )}
          </QueryState>
        </CardBodyFlush>
      </Card>

      {deliveries.data ? (
        <Pagination meta={deliveries.data} onPage={setPage} unit="deliveries" />
      ) : null}
    </div>
  );
}

function DeliveryRow({ event }: { event: WebhookEventResponse }) {
  return (
    <TR>
      <TD>
        <span className="text-sm text-ink">
          {event.eventType}
          {event.action ? <span className="text-ink-3">.{event.action}</span> : null}
        </span>
        {/* The delivery id is what GitHub's own UI calls a delivery, so it is what
            somebody comparing the two sides will paste into a search. */}
        {event.deliveryId ? (
          <span className="block truncate font-mono text-[11px] text-ink-3" title={event.deliveryId}>
            {event.deliveryId}
          </span>
        ) : null}
      </TD>
      <TD className="text-xs">
        {event.repositoryFullName ?? DASH}
        {event.pullRequestNumber == null ? '' : ` #${event.pullRequestNumber}`}
      </TD>
      <TD>
        <Badge tone={event.signatureValid ? SUCCESS_TONE : FAILURE_TONE}>
          {event.signatureValid ? 'Valid' : 'Invalid'}
        </Badge>
      </TD>
      <TD>
        <WebhookStatusBadge status={event.status} />
        {/* The reason a FAILED row failed, in the row rather than a tooltip. It is the
            only thing anybody opened this table to read. */}
        {event.errorMessage ? (
          <span className="mt-1 block text-[11px] leading-snug text-ink-3">
            {event.errorMessage}
          </span>
        ) : null}
      </TD>
      <TD align="right" className="text-sm tabular-nums">
        {event.attempts}
      </TD>
      <TD align="right" className="text-xs whitespace-nowrap" title={formatDateTime(event.receivedAt)}>
        {formatRelative(event.receivedAt)}
      </TD>
    </TR>
  );
}

/* --- Reading an open map ------------------------------------------------- */

/**
 * Three narrowing reads over a `DiagnosticMap`.
 *
 * The endpoints behind these are documented as free to change shape, so `data.pending as
 * number` would be a cast that compiles today and renders `NaN` the day somebody makes
 * it a string. `null` for "not what I expected" lets each caller draw a dash.
 */
function readString(data: DiagnosticMap, key: string): string | null {
  const value = data[key];
  return typeof value === 'string' && value.length > 0 ? value : null;
}

function readNumber(data: DiagnosticMap, key: string): number | null {
  const value = data[key];
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function readBoolean(data: DiagnosticMap, key: string): boolean | null {
  const value = data[key];
  return typeof value === 'boolean' ? value : null;
}
