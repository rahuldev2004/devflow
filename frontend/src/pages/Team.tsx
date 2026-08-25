import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';

import { LineChart } from '../components/charts/LineChart';
import { Sparkline } from '../components/charts/Sparkline';
import { Avatar } from '../components/ui/Avatar';
import { Card, CardBodyFlush, SectionHeading } from '../components/ui/Card';
import { Select } from '../components/ui/Field';
import { ScoreCell } from '../components/ui/Score';
import { LoadingPanel, QueryState, SkeletonRows } from '../components/ui/States';
import { TBody, TD, TH, THead, TR, Table, TableEmpty } from '../components/ui/Table';
import { analyticsApi } from '../lib/api';
import {
  countOf,
  formatCompactNumber,
  formatHours,
  formatScore,
  formatShortDate,
  humanizeEnum,
} from '../lib/format';
import { qk } from '../lib/queryClient';
import { CATEGORY_TONE } from '../lib/scores';
import {
  METRIC_PERIODS,
  type DeveloperAnalyticsResponse,
  type DeveloperMetricResponse,
  type MetricPeriod,
  type Uuid,
} from '../types/api';

/**
 * The team page: one row per developer for the most recent window that has data.
 *
 * Ordering is the backend's - productivity score, highest first - and is deliberately not
 * a control. A leaderboard whose sort the reader can change is a leaderboard where two
 * people quote different first places.
 */
export function Team() {
  // Not a `FilterSelect`. Period is a required choice with no "all" - the three values
  // are three different windows, and averaging them together is not a thing the API does.
  const [period, setPeriod] = useState<MetricPeriod>('WEEKLY');
  // One open at a time, as on the security table: two expanded panels turn a comparison
  // into a document.
  const [openId, setOpenId] = useState<Uuid | null>(null);

  const team = useQuery({
    queryKey: qk.analytics.team(period),
    queryFn: () => analyticsApi.team(period),
  });

  return (
    <div className="space-y-5">
      <SectionHeading title="Team" subtitle="Who moved what, and what it cost in findings" />

      {/* One row, above the table. */}
      <div className="flex flex-wrap items-center gap-2">
        <Select
          aria-label="Period"
          value={period}
          onChange={(event) => {
            setPeriod(event.target.value as MetricPeriod);
            // The open panel belongs to the old period's window. Leaving it expanded
            // would show one developer's monthly numbers under a weekly table.
            setOpenId(null);
          }}
          className="w-auto"
        >
          {METRIC_PERIODS.map((option) => (
            <option key={option} value={option}>
              {humanizeEnum(option)}
            </option>
          ))}
        </Select>
      </div>

      <Card>
        <CardBodyFlush>
          <QueryState query={team} skeleton={<SkeletonRows rows={6} className="p-4" />}>
            {(rows) => (
              <Table>
                <THead>
                  <TR>
                    <TH>Developer</TH>
                    <TH>Window</TH>
                    <TH align="right">Opened</TH>
                    <TH align="right">Merged</TH>
                    <TH align="right">Introduced</TH>
                    <TH align="right">Resolved</TH>
                    <TH align="right">Quality</TH>
                    <TH align="right">Security</TH>
                    <TH align="right">Productivity</TH>
                  </TR>
                </THead>
                <TBody>
                  {rows.length === 0 ? (
                    <TableEmpty colSpan={9}>
                      No metrics rolled up yet. One window is written per period on a
                      schedule, so the first numbers appear after it next runs.
                    </TableEmpty>
                  ) : (
                    rows.map((row) => (
                      <DeveloperRow
                        key={row.id}
                        row={row}
                        period={period}
                        open={openId === row.userId}
                        onToggle={() =>
                          setOpenId((current) => (current === row.userId ? null : row.userId))
                        }
                      />
                    ))
                  )}
                </TBody>
              </Table>
            )}
          </QueryState>
        </CardBodyFlush>
      </Card>
    </div>
  );
}

/**
 * One developer's window, with their history one click below it.
 *
 * `periodStart` is a column rather than a line in the page subtitle, because the rows do
 * not have to agree: the rollup runs on a schedule, so the newest window holding data for
 * one developer may be a week behind another's. A single shared date above the table
 * would be wrong for some of the rows it labelled.
 */
function DeveloperRow({
  row,
  period,
  open,
  onToggle,
}: {
  row: DeveloperMetricResponse;
  period: MetricPeriod;
  open: boolean;
  onToggle: () => void;
}) {
  const net = row.findingsResolved - row.findingsIntroduced;

  return (
    <>
      <TR>
        <TD>
          <button
            type="button"
            aria-expanded={open}
            onClick={onToggle}
            className="flex w-full items-center gap-2.5 text-left"
          >
            <Avatar name={row.userName} src={row.avatarUrl} size="sm" />
            <span className="truncate-flex text-sm font-medium text-ink transition-colors hover:text-brand-bright">
              {row.userName}
            </span>
          </button>
        </TD>
        <TD className="text-xs whitespace-nowrap">
          {formatShortDate(row.periodStart)}
          <span className="text-ink-3"> – {formatShortDate(row.periodEnd)}</span>
        </TD>
        <TD align="right" className="text-sm tabular-nums">
          {formatCompactNumber(row.pullRequestsOpened)}
        </TD>
        <TD align="right" className="text-sm tabular-nums">
          {formatCompactNumber(row.pullRequestsMerged)}
        </TD>
        {/* Introduced and resolved stay separate columns. The net is in the title, not on
            the page: a developer who introduced 20 and fixed 20 is not the same as one who
            touched nothing, and a single "0" says they are. */}
        <TD
          align="right"
          className="text-sm tabular-nums"
          title={`Net ${net >= 0 ? '+' : ''}${net} findings`}
        >
          {formatCompactNumber(row.findingsIntroduced)}
        </TD>
        <TD align="right" className="text-sm tabular-nums">
          {formatCompactNumber(row.findingsResolved)}
        </TD>
        <TD align="right">
          <ScoreCell score={row.avgQualityScore} />
        </TD>
        <TD align="right">
          <ScoreCell score={row.avgSecurityScore} />
        </TD>
        <TD align="right">
          <ScoreCell score={row.productivityScore} />
        </TD>
      </TR>

      {open ? (
        <TR>
          <TD colSpan={9} className="bg-canvas">
            <DeveloperPanel userId={row.userId} period={period} />
          </TD>
        </TR>
      ) : null}
    </>
  );
}

/**
 * One developer's last twelve windows, fetched only once the row is opened.
 *
 * A request per row would be twelve requests to render a table nobody has asked a question
 * of yet. This is the answer to the question the row provokes - "is that number a trend or
 * a bad week" - so it loads when the reader asks it.
 *
 * The period is the table's, not a choice made here. A panel with its own period control
 * would let the tile above and the line below disagree about which twelve windows they are.
 */
function DeveloperPanel({ userId, period }: { userId: Uuid; period: MetricPeriod }) {
  const developer = useQuery({
    queryKey: qk.analytics.developer(userId, period),
    queryFn: () => analyticsApi.developer(userId, period),
  });

  return (
    <QueryState query={developer} skeleton={<LoadingPanel label="Loading history…" />}>
      {(data) => (
        <div className="space-y-4 py-1">
          <div className="grid gap-3 sm:grid-cols-3">
            <Metric
              label="Pull requests merged"
              total={data.pullRequestsMerged}
              values={data.windows.map((window) => window.pullRequestsMerged)}
              period={period}
            />
            <Metric
              label="Findings resolved"
              total={data.findingsResolved}
              values={data.windows.map((window) => window.findingsResolved)}
              period={period}
            />
            <Metric
              label="Commits"
              total={data.commitsCount}
              values={data.windows.map((window) => window.commitsCount)}
              period={period}
            />
          </div>

          <ScoreTrend data={data} />

          <p className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-ink-3">
            <span>{formatCompactNumber(data.pullRequestsReviewed)} reviewed</span>
            {/* Plain ink, and the signs carry it. Green additions and red deletions is diff
                notation, where red means "removed"; in a metrics row it reads as a demerit,
                and deleting code is usually the good day. */}
            <span className="tabular-nums">
              +{formatCompactNumber(data.linesAdded)} −{formatCompactNumber(data.linesDeleted)} lines
            </span>
            <span>{formatCompactNumber(data.findingsIntroduced)} findings introduced</span>
            {data.criticalFindings > 0 ? (
              <span className="text-bad">{data.criticalFindings} critical</span>
            ) : null}
            {data.avgMergeTimeHours == null ? null : (
              <span>{formatHours(data.avgMergeTimeHours)} to merge</span>
            )}
            <span>
              {formatShortDate(data.from)} – {formatShortDate(data.to)}
            </span>
          </p>
        </div>
      )}
    </QueryState>
  );
}

/**
 * A total and the shape behind it.
 *
 * No colour argument: each of these is the only series in its own box, so a hue would
 * carry no identity - three different ones would imply a relationship between three
 * unrelated measures. The label says which measure it is.
 */
function Metric({
  label,
  total,
  values,
  period,
}: {
  label: string;
  total: number;
  values: readonly number[];
  period: MetricPeriod;
}) {
  return (
    <div className="rounded-lg border border-line bg-surface p-3">
      <p className="text-xs text-ink-3">{label}</p>
      <p className="mt-0.5 text-lg font-semibold tabular-nums text-ink">
        {formatCompactNumber(total)}
      </p>
      <Sparkline
        values={values}
        height={32}
        className="mt-2"
        label={`${label}, last ${countOf(values.length, humanizeEnum(period).toLowerCase() + ' window')}`}
      />
    </div>
  );
}

/**
 * Quality and security across the windows.
 *
 * The x-axis is the windows that have rows, evenly spaced - a period with no activity is
 * absent from the rollup rather than stored as a zero, so a gap closes up instead of
 * showing as a dip. The labels are the window start dates, which is where a reader can
 * see the gap. Pinned to 0-100 for the same reason as everywhere else: these are scores,
 * and an axis fitted to the data turns three points of drift into a cliff.
 */
function ScoreTrend({ data }: { data: DeveloperAnalyticsResponse }) {
  return (
    <LineChart
      label={`Average quality and security scores for ${data.userName} across ${data.windows.length} windows`}
      labels={data.windows.map((window) => formatShortDate(window.periodStart))}
      series={[
        {
          key: 'avgQualityScore',
          label: 'Quality',
          values: data.windows.map((window) => window.avgQualityScore),
          color: CATEGORY_TONE.QUALITY.css,
        },
        {
          key: 'avgSecurityScore',
          label: 'Security',
          values: data.windows.map((window) => window.avgSecurityScore),
          color: CATEGORY_TONE.SECURITY.css,
        },
      ]}
      min={0}
      max={100}
      height={200}
      xTitle="Window"
      valueTitle="Score"
      valueFormat={formatScore}
      emptyMessage="No scored windows in this range."
    />
  );
}
