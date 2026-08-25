import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';

import { Badge } from '../components/ui/Badge';
import { Button } from '../components/ui/Button';
import { Card, CardBodyFlush, SectionHeading } from '../components/ui/Card';
import { FilterSelect, Select } from '../components/ui/Field';
import { Pagination } from '../components/ui/Pagination';
import { QueryState, SkeletonRows } from '../components/ui/States';
import { TBody, TD, TH, THead, TR, Table, TableEmpty } from '../components/ui/Table';
import { auditApi } from '../lib/api';
import type { AuditLogParams } from '../lib/api';
import { DASH, formatDateTime, formatRelative, humanizeEnum } from '../lib/format';
import { qk, queryClient } from '../lib/queryClient';
import { FAILURE_TONE, SUCCESS_TONE } from '../lib/scores';
import type { AuditLogResponse } from '../types/api';

/**
 * The audit trail. ADMIN only, and the last screen in the app.
 *
 * No role check in here: the route is wrapped in `ProtectedRoute roles={['ADMIN']}` and
 * the sidebar entry carries the same list, so a DEVELOPER never reaches this component.
 * A second gate inside it would be a second place to get the answer wrong.
 *
 * The reason it is gated at all is the `From` column. The trail records who did what from
 * which address, and an address per action is enough to turn an accountability feature
 * into an internal surveillance tool - which is the backend's own stated reason for the
 * `hasRole('ADMIN')` on the whole controller. It is still shown rather than dropped: the
 * one question this page exists to answer during an incident is "was that us", and an
 * audit log without the origin keeps the sensitivity and loses the point.
 *
 * Read-only, like the endpoint. There is no way to delete or amend an entry here because
 * there is none on the API, and a trail an administrator can edit proves nothing about an
 * administrator.
 */
export function AuditLog() {
  const [action, setAction] = useState<string | undefined>();
  const [lookback, setLookback] = useState<Lookback>(() => lookbackFor('all'));
  const [page, setPage] = useState(0);

  const params: AuditLogParams = { action, since: lookback.since, page, size: PAGE_SIZE };
  const entries = useQuery({
    queryKey: qk.audit.list(params),
    queryFn: () => auditApi.list(params),
  });

  const filtered = action != null || lookback.since != null;

  return (
    <div className="space-y-5">
      <SectionHeading title="Audit log" subtitle="Who did what, and from where" />

      {/* One filter row, above the table. */}
      <div className="flex flex-wrap items-center gap-2">
        <ActionFilter
          value={action}
          onChange={(value) => {
            setAction(value);
            setPage(0);
          }}
        />

        {/* Not a `FilterSelect`: there is always a window, and "All time" is one of the
            choices rather than the absence of a choice. */}
        <Select
          aria-label="Time range"
          value={lookback.range}
          onChange={(event) => {
            setLookback(lookbackFor(event.target.value as RangeKey));
            setPage(0);
          }}
          className="w-auto"
        >
          {RANGES.map((option) => (
            <option key={option.key} value={option.key}>
              {option.label}
            </option>
          ))}
        </Select>

        <Button
          variant="ghost"
          size="sm"
          onClick={() => {
            // Two things, because either alone leaves a case unhandled. Re-anchoring moves
            // "last hour" to the hour ending now; invalidating covers "All time", where
            // there is no anchor to move, so the state would not change and nothing would
            // refetch.
            setLookback(lookbackFor(lookback.range));
            setPage(0);
            void queryClient.invalidateQueries({ queryKey: qk.audit.all });
          }}
        >
          Refresh
        </Button>

        {/* The anchor, spelled out. "Last 24 hours" is 24 hours before the moment it was
            picked, not before now, and a reader comparing this table against a clock is
            entitled to know which moment that was. */}
        {lookback.since ? (
          <span className="text-xs text-ink-3">since {formatDateTime(lookback.since)}</span>
        ) : null}
      </div>

      <Card>
        <CardBodyFlush>
          <QueryState query={entries} skeleton={<SkeletonRows rows={8} className="p-4" />}>
            {(result) => (
              <Table>
                <THead>
                  <TR>
                    <TH>When</TH>
                    <TH>Actor</TH>
                    <TH>Action</TH>
                    <TH>Detail</TH>
                    <TH>From</TH>
                    <TH align="right">Result</TH>
                  </TR>
                </THead>
                <TBody>
                  {result.content.length === 0 ? (
                    <TableEmpty colSpan={6}>
                      {filtered
                        ? 'No entries in that window.'
                        : 'Nothing recorded yet. Entries are written as people sign in and act, so the first ones appear once the app is used.'}
                    </TableEmpty>
                  ) : (
                    result.content.map((entry) => <AuditRow key={entry.id} entry={entry} />)
                  )}
                </TBody>
              </Table>
            )}
          </QueryState>
        </CardBodyFlush>
      </Card>

      {entries.data ? <Pagination meta={entries.data} onPage={setPage} unit="entries" /> : null}
    </div>
  );
}

/* --- Filters ------------------------------------------------------------- */

/**
 * The action names that have rows behind them.
 *
 * From the API rather than a constant in this file, and that is the point of the endpoint:
 * the actions are whatever `@Audited` happens to be on today, so a hardcoded list would
 * offer filters that match nothing and miss the one somebody added last week. A fresh
 * install answers with an empty list, which renders as "All actions" alone - correct,
 * because there is nothing to filter.
 */
function ActionFilter({
  value,
  onChange,
}: {
  value: string | undefined;
  onChange: (value: string | undefined) => void;
}) {
  const actions = useQuery({ queryKey: qk.audit.actions(), queryFn: auditApi.actions });

  return (
    <FilterSelect
      label="Action"
      allLabel="All actions"
      value={value}
      onChange={onChange}
      options={actions.data ?? []}
      format={humanizeEnum}
    />
  );
}

/* --- Time range ----------------------------------------------------------
 *
 * Two filters above, and the two the API offers that are deliberately not there.
 *
 * `userId` takes a UUID, and nothing in the app can produce one for a person: there is no
 * endpoint that lists users, and the field this page displays is `actorEmail` - a plain
 * string, which on a failed sign-in is the address somebody *claimed*, with no row behind
 * it. A text box asking an administrator to paste a UUID is a control nobody can fill, so
 * that filter is left to whoever is calling the API directly.
 *
 * `success` does not exist as a parameter. Filtering the fetched page in the browser would
 * be worse than not filtering: the counts under the table come from the server, so it
 * would say 240 entries while showing six. Failures get prominence instead - a tinted row
 * and a red badge - which is what a filter would have been used to find.
 * ----------------------------------------------------------------------- */

/** The windows offered, coarsest last. `hours` is what turns into an instant. */
const RANGES = [
  { key: 'all', label: 'All time', hours: null },
  { key: '1h', label: 'Last hour', hours: 1 },
  { key: '24h', label: 'Last 24 hours', hours: 24 },
  { key: '7d', label: 'Last 7 days', hours: 24 * 7 },
  { key: '30d', label: 'Last 30 days', hours: 24 * 30 },
] as const satisfies readonly { key: string; label: string; hours: number | null }[];

type RangeKey = (typeof RANGES)[number]['key'];

/** The chosen window, and the instant it resolved to. */
interface Lookback {
  range: RangeKey;
  /** Absent for "All time", which sends no `since` at all. */
  since?: string;
}

/**
 * A relative window as an absolute instant, resolved once.
 *
 * The API takes an instant and not "last N hours" on purpose, and the arithmetic lives
 * here. Resolving it in state rather than during render is what makes the query key
 * stable: `since: new Date(Date.now() - hour).toISOString()` computed inline is a
 * different string every render, so it is a different query key every render, so the page
 * refetches forever.
 *
 * The frozen anchor is also the better reading. During an incident the window a reader
 * wants is a specific stretch of the past, and a table whose contents slide out from under
 * them while they scroll is not that.
 */
function lookbackFor(range: RangeKey): Lookback {
  const hours = RANGES.find((option) => option.key === range)?.hours ?? null;
  if (hours == null) {
    return { range };
  }
  return { range, since: new Date(Date.now() - hours * 3_600_000).toISOString() };
}

/**
 * Deliberately denser than the other tables in the app.
 *
 * Every row here is one line of a log rather than a record somebody opens, and the reader
 * is scanning for a shape - a burst of failures, the same address twice - which needs rows
 * on one screen more than it needs air between them. Well under the backend's cap of 100.
 */
const PAGE_SIZE = 25;

/* --- Rows ---------------------------------------------------------------- */

/**
 * One entry.
 *
 * A failed entry is tinted rather than recoloured. `success: false` means the action did
 * not happen - refused, or broken - and it is usually the row somebody opened this page to
 * find, so it needs to be visible while scrolling past two hundred others. Repainting the
 * text red instead would make six columns of ordinary facts look like six alarms; the wash
 * marks the row and the badge says what happened to it.
 */
function AuditRow({ entry }: { entry: AuditLogResponse }) {
  return (
    <TR className={entry.success ? undefined : 'bg-bad/5'}>
      <TD className="text-xs whitespace-nowrap" title={formatDateTime(entry.createdAt)}>
        {formatRelative(entry.createdAt)}
      </TD>

      <TD>
        {entry.actorEmail ? (
          // Text, never a link and never joined to a user page. On a failed sign-in this
          // is an address somebody typed, so treating it as an identity the app knows
          // about would be the page agreeing with them.
          <div className="max-w-[14rem]">
            <span className="block truncate text-sm text-ink" title={entry.actorEmail}>
              {entry.actorEmail}
            </span>
          </div>
        ) : (
          <span className="text-sm text-ink-3">Anonymous</span>
        )}
      </TD>

      <TD>
        <span className="block text-sm font-medium whitespace-nowrap text-ink">
          {humanizeEnum(entry.action)}
        </span>
        {entry.entityType ? (
          <span className="block text-[11px] text-ink-3" title={entityTitle(entry)}>
            {humanizeEnum(entry.entityType)}
          </span>
        ) : null}
      </TD>

      <TD>
        <div className="max-w-[24rem]">
          {entry.description ? (
            <span className="block truncate text-sm" title={entry.description}>
              {entry.description}
            </span>
          ) : null}
          {entry.path ? (
            <span className="block truncate font-mono text-[11px] text-ink-3" title={requestLine(entry)}>
              {requestLine(entry)}
            </span>
          ) : null}
          {entry.description == null && entry.path == null ? (
            <span className="text-sm text-ink-3">{DASH}</span>
          ) : null}
        </div>
      </TD>

      <TD className="font-mono text-xs whitespace-nowrap">{entry.ipAddress ?? DASH}</TD>

      <TD align="right" className="whitespace-nowrap">
        <Badge tone={entry.success ? SUCCESS_TONE : FAILURE_TONE}>
          {entry.success ? 'OK' : 'Failed'}
        </Badge>
        {/* The status code carries the reason the badge cannot: a 403 was refused and a
            500 broke, and those want different people. */}
        {entry.statusCode == null ? null : (
          <span className="ml-2 font-mono text-xs tabular-nums text-ink-3">{entry.statusCode}</span>
        )}
      </TD>
    </TR>
  );
}

/**
 * What the entry points at, for a hover.
 *
 * The id is a UUID, and it belongs in a `title` rather than a column. Printed in every row
 * it would be the widest thing on the page and the least often read; the reader who needs
 * one needs exactly one.
 */
function entityTitle(entry: AuditLogResponse): string {
  return [entry.entityType, entry.entityId].filter(Boolean).join(' ');
}

/** `POST /api/demo/simulate-webhook`, or just the path when the method is missing. */
function requestLine(entry: AuditLogResponse): string {
  return entry.httpMethod ? `${entry.httpMethod} ${entry.path ?? ''}`.trim() : (entry.path ?? '');
}
