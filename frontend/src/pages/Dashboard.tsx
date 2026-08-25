import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';

import { useAuth } from '../auth/useAuth';
import { DonutChart } from '../components/charts/DonutChart';
import { LineChart } from '../components/charts/LineChart';
import { Badge } from '../components/ui/Badge';
import {
  Card,
  CardBody,
  CardBodyFlush,
  CardHeader,
  SectionHeading,
  StatCard,
} from '../components/ui/Card';
import { EmptyState, QueryState, SkeletonCards, SkeletonRows } from '../components/ui/States';
import { analyticsApi, pullRequestsApi } from '../lib/api';
import type { PullRequestListParams } from '../lib/api';
import { cn } from '../lib/cn';
import {
  countOf,
  formatCompactNumber,
  formatHours,
  formatRelative,
  formatScore,
  formatShortDate,
  humanizeEnum,
} from '../lib/format';
import { qk } from '../lib/queryClient';
import { SEVERITY_TONE, countFor, scoreTone } from '../lib/scores';
import {
  SEVERITIES,
  type AnalyticsOverviewResponse,
  type PullRequestResponse,
  type TopRuleResponse,
} from '../types/api';

/**
 * The five numbers worth interrupting someone for.
 *
 * Each tile carries the comparison that makes it mean something - 42 pull requests is
 * not a fact until you know 7 of them are open. `accent` is spent only where the number
 * is a verdict rather than a measurement: a critical vulnerability count is red at 1,
 * while a repository count is never anything but ink.
 */
function Tiles({ data }: { data: AnalyticsOverviewResponse }) {
  const critical = data.criticalSecurityFindings;

  return (
    <div className="grid grid-cols-2 gap-3 lg:grid-cols-5">
      <StatCard
        label="Open pull requests"
        value={formatCompactNumber(data.openPullRequests)}
        hint={`${formatCompactNumber(data.pullRequests)} total · ${formatCompactNumber(data.mergedPullRequests)} merged`}
      />
      <StatCard
        label="Reviews completed"
        value={formatCompactNumber(data.reviewsCompleted)}
        hint={`Last ${data.windowDays} days`}
      />
      <StatCard
        label="Open findings"
        value={formatCompactNumber(data.openFindings)}
        hint={`${formatCompactNumber(data.openSecurityFindings)} of them security`}
      />
      <StatCard
        label="Critical vulnerabilities"
        value={formatCompactNumber(critical)}
        // Red at one, ink at zero. A permanently red tile stops being a signal.
        accent={critical > 0 ? 'text-bad' : undefined}
        hint={critical > 0 ? 'Needs attention now' : 'Nothing critical open'}
      />
      <StatCard
        label="Average score"
        value={formatScore(data.avgOverallScore)}
        hint={
          data.avgMergeTimeHours == null
            ? `Across ${countOf(data.repositories, 'repository', 'repositories')}`
            : `${formatHours(data.avgMergeTimeHours)} median merge time`
        }
      />
    </div>
  );
}

/**
 * Two charts, side by side, answering two different questions.
 *
 * Deliberately not one: "how many opened each day" is a rate over time and "what kind of
 * findings" is a composition. Sharing an axis between them would put a count of pull
 * requests and a count of findings on the same scale, which is a number nobody has.
 */
function Charts({ data }: { data: AnalyticsOverviewResponse }) {
  const trend = data.pullRequestsOpenedPerDay;
  const slices = SEVERITIES.map((severity) => ({
    key: severity,
    label: humanizeEnum(severity),
    value: countFor(data.findingsBySeverity, severity),
    // Severity has its own palette. Reading a CRITICAL slice in the categorical
    // series-1 purple would make the legend the only place the danger is stated.
    color: SEVERITY_TONE[severity].css,
  }));

  return (
    <div className="grid gap-4 xl:grid-cols-3">
      <Card className="xl:col-span-2">
        <CardHeader
          title="Pull requests opened"
          subtitle={`Per day, last ${data.windowDays} days`}
        />
        <CardBody>
          <LineChart
            label={`Pull requests opened per day over the last ${data.windowDays} days`}
            labels={trend.map((point) => formatShortDate(point.date))}
            series={[{ key: 'opened', label: 'Opened', values: trend.map((point) => point.count) }]}
            area
            integral
            valueTitle="Pull requests"
            xTitle="Day"
            height={220}
            emptyMessage="No pull requests opened in this window."
          />
        </CardBody>
      </Card>

      <Card>
        <CardHeader title="Open findings" subtitle="By severity" />
        <CardBody className="flex justify-center">
          <DonutChart
            label="Open findings by severity"
            slices={slices}
            centerLabel="Open"
            size={220}
            emptyMessage="No open findings."
          />
        </CardBody>
      </Card>
    </div>
  );
}

/** One row of the open-pull-requests list. The whole row is the link, not just the title. */
function PullRequestRow({ pullRequest }: { pullRequest: PullRequestResponse }) {
  const blocking = pullRequest.criticalFindingsCount + pullRequest.highFindingsCount;

  return (
    <li>
      <Link
        to={`/pull-requests/${pullRequest.id}`}
        className="flex items-center gap-3 px-4 py-3 transition-colors hover:bg-raised"
      >
        <div className="min-w-0 flex-1">
          <p className="truncate text-sm font-medium text-ink">{pullRequest.title}</p>
          <p className="mt-0.5 truncate text-xs text-ink-3">
            {pullRequest.repositoryFullName} #{pullRequest.number}
            {pullRequest.authorLogin ? ` · ${pullRequest.authorLogin}` : ''}
            {pullRequest.openedAt ? ` · ${formatRelative(pullRequest.openedAt)}` : ''}
          </p>
        </div>

        {/* The count that decides whether this one can merge, and nothing else. A row
            listing all five severities is a table, and the table has its own page. */}
        {blocking > 0 ? (
          <Badge tone={SEVERITY_TONE.CRITICAL}>{blocking} blocking</Badge>
        ) : null}

        <span className={cn('w-8 text-right text-sm font-semibold', scoreTone(pullRequest.overallScore).text)}>
          {formatScore(pullRequest.overallScore)}
        </span>
      </Link>
    </li>
  );
}

/**
 * Six open pull requests and the rules that keep firing.
 *
 * The list is its own query because it is its own resource - the overview aggregate
 * counts pull requests, it does not carry them. The rules panel needs no query at all:
 * `topRules` arrived with the overview, so it renders from data already on the page.
 */
const OPEN_PULL_REQUESTS: PullRequestListParams = { state: 'OPEN', size: 6 };

function Activity({ topRules }: { topRules: readonly TopRuleResponse[] }) {
  const open = useQuery({
    queryKey: qk.pullRequests.list(OPEN_PULL_REQUESTS),
    queryFn: () => pullRequestsApi.list(OPEN_PULL_REQUESTS),
  });

  return (
    <div className="grid gap-4 xl:grid-cols-3">
      <Card className="xl:col-span-2">
        <CardHeader
          title="Open pull requests"
          subtitle="Waiting on a review"
          actions={
            <Link
              to="/pull-requests"
              className="text-sm font-medium text-brand-bright transition-colors hover:text-ink"
            >
              View all
            </Link>
          }
        />
        <CardBodyFlush>
          <QueryState query={open} skeleton={<SkeletonRows rows={5} className="p-4" />}>
            {(page) =>
              page.content.length === 0 ? (
                <EmptyState
                  title="Nothing open"
                  description="Every pull request on your repositories has been merged or closed."
                />
              ) : (
                <ul className="divide-y divide-line">
                  {page.content.map((pullRequest) => (
                    <PullRequestRow key={pullRequest.id} pullRequest={pullRequest} />
                  ))}
                </ul>
              )
            }
          </QueryState>
        </CardBodyFlush>
      </Card>

      <Card>
        <CardHeader title="Most frequent rules" subtitle="Across open findings" />
        <CardBodyFlush>
          {topRules.length === 0 ? (
            <EmptyState title="No findings yet" description="Run a review to see which rules fire most." />
          ) : (
            <ul className="divide-y divide-line">
              {topRules.slice(0, 6).map((rule) => (
                <li key={rule.ruleId} className="flex items-center gap-3 px-4 py-2.5">
                  <span
                    className={cn('size-1.5 shrink-0 rounded-full', SEVERITY_TONE[rule.severity].fill)}
                    aria-hidden="true"
                  />
                  <span className="min-w-0 flex-1 truncate text-sm text-ink-2" title={rule.ruleId}>
                    {rule.title}
                  </span>
                  {/* The count in ink, not in the severity colour: the dot already
                      states the severity, and a coloured number reads as a verdict
                      about the number itself. */}
                  <span className="shrink-0 text-sm font-semibold text-ink">
                    {formatCompactNumber(rule.count)}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </CardBodyFlush>
      </Card>
    </div>
  );
}

/**
 * The landing screen after sign-in.
 *
 * One query. `/analytics/overview` is a single aggregate the backend computes in one
 * pass, so the whole page shares one loading state and one error state instead of six
 * cards each spinning on their own schedule.
 */
export function Dashboard() {
  const { user } = useAuth();
  const overview = useQuery({ queryKey: qk.analytics.overview(), queryFn: analyticsApi.overview });

  // First word of whatever they registered with. Not a parsed "first name" - plenty of
  // names do not split that way, and getting it wrong is worse than being brief.
  const greeting = user?.name.trim().split(/\s+/)[0];

  return (
    <div className="space-y-6">
      <SectionHeading
        title={greeting ? `Welcome back, ${greeting}` : 'Dashboard'}
        subtitle="Everything open across your repositories, and how the last two weeks went."
      />

      <QueryState query={overview} skeleton={<SkeletonCards count={5} />}>
        {(data) => (
          <>
            <Tiles data={data} />
            <Charts data={data} />
            <Activity topRules={data.topRules} />
          </>
        )}
      </QueryState>
    </div>
  );
}
