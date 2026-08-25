import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';

import { BarChart } from '../components/charts/BarChart';
import { DonutChart } from '../components/charts/DonutChart';
import { HeatStrip } from '../components/charts/HeatStrip';
import { LineChart } from '../components/charts/LineChart';
import { RadarChart } from '../components/charts/RadarChart';
import type { RadarSeries } from '../components/charts/RadarChart';
import { Card, CardBody, CardHeader, SectionHeading, StatCard } from '../components/ui/Card';
import { FilterSelect } from '../components/ui/Field';
import { QueryState, SkeletonCards } from '../components/ui/States';
import { analyticsApi, repositoriesApi } from '../lib/api';
import {
  countOf,
  formatCompactNumber,
  formatDateTime,
  formatDuration,
  formatEffort,
  formatHours,
  formatRelative,
  formatScore,
  formatShortDate,
  humanizeEnum,
} from '../lib/format';
import { qk } from '../lib/queryClient';
import {
  CATEGORY_TONE,
  DETAIL_DIMENSIONS,
  PR_STATE_TONE,
  SEVERITY_TONE,
  chartColor,
  countFor,
  dimensionValues,
} from '../lib/scores';
import type { ScoreDimension } from '../lib/scores';
import {
  FINDING_CATEGORIES,
  PULL_REQUEST_STATES,
  SEVERITIES,
  type AnalyticsOverviewResponse,
  type RepositoryAnalyticsResponse,
  type RepositoryResponse,
  type Uuid,
} from '../types/api';

/**
 * The analytics page.
 *
 * One control, and it changes the subject rather than narrowing it: `/analytics/overview`
 * takes no parameters, so "All repositories" and a named repository are two different
 * endpoints returning two different shapes. Pretending otherwise - a filter that greys
 * half the cards out - would be the same work with a worse explanation.
 */
export function Analytics() {
  const [repositoryId, setRepositoryId] = useState<Uuid | undefined>();

  return (
    <div className="space-y-5">
      <SectionHeading title="Analytics" subtitle="Where the review effort is going" />

      {/* The filter row. One row, above every chart on the page - a period control per
          card is how two cards end up showing different weeks and nobody notices. */}
      <div className="flex flex-wrap items-center gap-2">
        <RepositoryFilter value={repositoryId} onChange={setRepositoryId} />
      </div>

      {repositoryId ? <RepositoryView repositoryId={repositoryId} /> : <Overview />}
    </div>
  );
}

/**
 * The repository picker.
 *
 * Always rendered, even for a single repository - unlike the filter on the pull request
 * list, this one is not narrowing a list but choosing between two views, and hiding it
 * would leave the per-repository charts unreachable.
 */
function RepositoryFilter({
  value,
  onChange,
}: {
  value: Uuid | undefined;
  onChange: (value: Uuid | undefined) => void;
}) {
  const repositories = useQuery({ queryKey: qk.repositories.list(), queryFn: repositoriesApi.list });
  const list = repositories.data ?? [];
  const names = new Map(list.map((repository) => [repository.id, repository.fullName]));

  return (
    <FilterSelect
      label="Scope"
      allLabel="All repositories"
      value={value}
      onChange={onChange}
      options={list.map((repository) => repository.id)}
      format={(id) => names.get(id) ?? id}
    />
  );
}

/* --- Everything, everywhere ---------------------------------------------- */

function Overview() {
  const overview = useQuery({ queryKey: qk.analytics.overview(), queryFn: analyticsApi.overview });

  return (
    <QueryState query={overview} skeleton={<SkeletonCards count={6} />}>
      {(data) => (
        <div className="space-y-4">
          <OverviewTiles data={data} />
          <OverviewCharts data={data} />
          <Footnote data={data} />
        </div>
      )}
    </QueryState>
  );
}

function OverviewTiles({ data }: { data: AnalyticsOverviewResponse }) {
  return (
    <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
      <StatCard
        label="Repositories"
        value={data.repositories}
        hint={countOf(data.developers, 'developer')}
      />
      <StatCard
        label="Pull requests"
        value={formatCompactNumber(data.pullRequests)}
        hint={`${data.openPullRequests} open · ${data.mergedPullRequests} merged`}
      />
      <StatCard
        label="Reviews completed"
        value={formatCompactNumber(data.reviewsCompleted)}
        hint={
          data.avgAnalysisDurationMs == null
            ? undefined
            : `${formatDuration(data.avgAnalysisDurationMs)} average`
        }
      />
      <StatCard label="Open findings" value={formatCompactNumber(data.openFindings)} />
      <StatCard
        label="Critical vulnerabilities"
        value={data.criticalSecurityFindings}
        hint={`${data.openSecurityFindings} security findings open`}
        // Coloured only when there are some. A permanent red tile is wallpaper.
        accent={data.criticalSecurityFindings > 0 ? 'text-bad' : undefined}
      />
      <StatCard
        label="Average score"
        value={formatScore(data.avgOverallScore)}
        hint={
          data.avgSecurityScore == null ? undefined : `Security ${formatScore(data.avgSecurityScore)}`
        }
      />
    </div>
  );
}

/**
 * Five charts, each answering one question the others do not.
 *
 * The activity calendar is deliberately not the line chart the dashboard draws over the
 * same series. A line answers "is the rate going up"; the dashboard already answers that,
 * and repeating it here would be a second copy of one reading. A calendar answers "when
 * does the work happen" - the weekday and weekend pattern, which a line flattens into
 * noise because it has no idea which points are Saturdays.
 */
function OverviewCharts({ data }: { data: AnalyticsOverviewResponse }) {
  const trend = data.pullRequestsOpenedPerDay;

  return (
    <div className="grid gap-4 xl:grid-cols-3">
      <Card>
        <CardHeader
          title="When work happens"
          subtitle={`Pull requests opened, last ${countOf(data.windowDays, 'day')}`}
        />
        <CardBody className="flex justify-center">
          {/* A 24px pitch, against the component's 15px default. The cells are the hit
              targets, and a calendar is the one form that cannot make them bigger by
              having fewer of them. */}
          <HeatStrip
            label={`Pull requests opened per day over the last ${data.windowDays} days`}
            days={trend.map((point) => ({ date: point.date, value: point.count }))}
            cell={20}
            gap={4}
            unit="pull request"
            emptyMessage="No pull requests opened in this window."
          />
        </CardBody>
      </Card>

      <Card>
        <CardHeader title="Pull requests by state" />
        <CardBody className="flex justify-center">
          <DonutChart
            label="Pull requests by state"
            centerLabel="Total"
            size={220}
            slices={PULL_REQUEST_STATES.map((state) => ({
              key: state,
              label: humanizeEnum(state),
              value: countFor(data.pullRequestsByState, state),
              // A state's colour means something - merged is not "series 2".
              color: PR_STATE_TONE[state].css,
            }))}
            emptyMessage="No pull requests imported yet."
          />
        </CardBody>
      </Card>

      <Card>
        <CardHeader title="Open findings by severity" />
        <CardBody className="flex justify-center">
          <DonutChart
            label="Open findings by severity"
            centerLabel="Findings"
            size={220}
            slices={SEVERITIES.map((severity) => ({
              key: severity,
              label: humanizeEnum(severity),
              value: countFor(data.findingsBySeverity, severity),
              color: SEVERITY_TONE[severity].css,
            }))}
            emptyMessage="Nothing open."
          />
        </CardBody>
      </Card>

      <Card className="xl:col-span-3">
        <CardHeader title="Rules firing most" subtitle="Across every repository" />
        <CardBody>
          <BarChart
            label="Findings per rule"
            categories={data.topRules.map((rule) => rule.title)}
            series={[
              {
                key: 'findings',
                label: 'Findings',
                values: data.topRules.map((rule) => rule.count),
                // One series, one hue. The severity of each rule is in the row label and
                // the table twin - painting the bars by it would read as five series.
                color: chartColor(0),
              },
            ]}
            categoryTitle="Rule"
            valueTitle="Findings"
            emptyMessage="No findings recorded yet."
          />
        </CardBody>
      </Card>

      <Card className="xl:col-span-3">
        <CardHeader title="Vulnerability types" subtitle="Open security findings by kind" />
        <CardBody>
          <BarChart
            label="Open security findings by vulnerability type"
            categories={data.topVulnerabilities.map((row) => humanizeEnum(row.vulnerabilityType))}
            series={[
              {
                key: 'count',
                label: 'Findings',
                values: data.topVulnerabilities.map((row) => row.count),
                color: chartColor(1),
              },
            ]}
            categoryTitle="Vulnerability"
            valueTitle="Findings"
            emptyMessage="No open vulnerabilities."
          />
        </CardBody>
      </Card>
    </div>
  );
}

/**
 * The two things that fit in a sentence, and when the sentence was written.
 *
 * A tile for "average merge time" would be a card holding four words. `generatedAt` is
 * here because these are rolled-up figures rather than live counters, and a reader
 * comparing them against the pull request list is entitled to know how old they are.
 */
function Footnote({ data }: { data: AnalyticsOverviewResponse }) {
  return (
    <p className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-ink-3">
      {data.avgMergeTimeHours == null ? null : (
        <span>Average time to merge {formatHours(data.avgMergeTimeHours)}</span>
      )}
      <span title={formatDateTime(data.generatedAt)}>
        Rolled up {formatRelative(data.generatedAt)}
      </span>
    </p>
  );
}

/* --- One repository ------------------------------------------------------ */

/**
 * The charted view of a single repository.
 *
 * Deliberately not what `/repositories/:id` shows. That page answers "what is this and
 * who can see it" with the five current scores as meters; this one answers "which way is
 * it going", which needs `scoreHistory` and a comparison against the other repositories.
 */
function RepositoryView({ repositoryId }: { repositoryId: Uuid }) {
  const analytics = useQuery({
    queryKey: qk.analytics.repository(repositoryId),
    queryFn: () => analyticsApi.repository(repositoryId),
  });

  return (
    <QueryState query={analytics} skeleton={<SkeletonCards count={6} />}>
      {(data) => (
        <div className="space-y-4">
          <RepositoryTiles data={data} />

          <div className="grid gap-4 xl:grid-cols-2">
            <Card className="xl:col-span-2">
              <CardHeader title="Score history" subtitle="Every completed analysis, oldest first" />
              <CardBody>
                <ScoreHistory data={data} />
              </CardBody>
            </Card>

            <Card>
              <CardHeader title="Score profile" subtitle="Against the other repositories" />
              <CardBody className="flex justify-center">
                <Profile data={data} />
              </CardBody>
            </Card>

            <Card>
              <CardHeader title="Open findings" subtitle="By category" />
              <CardBody className="flex justify-center">
                <DonutChart
                  label="Open findings by category"
                  centerLabel="Open"
                  size={220}
                  slices={FINDING_CATEGORIES.map((category) => ({
                    key: category,
                    label: humanizeEnum(category),
                    value: countFor(data.findingsByCategory, category),
                    // The same four hues the category badges use everywhere else. A
                    // SECURITY slice that is chart-2 here and chart-1 on the review page
                    // makes the legend the only place the category is stated.
                    color: CATEGORY_TONE[category].css,
                  }))}
                  emptyMessage="Nothing open."
                />
              </CardBody>
            </Card>
          </div>

          <p className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-ink-3">
            <span>
              {data.lastAnalyzedAt
                ? `Last analysed ${formatRelative(data.lastAnalyzedAt)}`
                : 'Never analysed'}
            </span>
            <Link
              to={`/repositories/${data.repositoryId}`}
              className="text-brand-bright transition-colors hover:text-ink"
            >
              Open {data.fullName}
            </Link>
          </p>
        </div>
      )}
    </QueryState>
  );
}

function RepositoryTiles({ data }: { data: RepositoryAnalyticsResponse }) {
  return (
    <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
      <StatCard
        label="Pull requests"
        value={formatCompactNumber(data.pullRequests)}
        hint={`${data.openPullRequests} still open`}
      />
      <StatCard label="Reviews completed" value={formatCompactNumber(data.reviewsCompleted)} />
      <StatCard
        label="Open findings"
        value={formatCompactNumber(data.openFindings)}
        hint={`${formatCompactNumber(data.openSecurityFindings)} of them security`}
      />
      <StatCard
        label="Critical vulnerabilities"
        value={data.criticalSecurityFindings}
        accent={data.criticalSecurityFindings > 0 ? 'text-bad' : undefined}
        hint={data.criticalSecurityFindings > 0 ? 'Needs attention now' : 'Nothing critical open'}
      />
      <StatCard
        label="Overall score"
        value={formatScore(data.overallScore)}
        hint={
          data.avgPullRequestScore == null
            ? undefined
            : `${formatScore(data.avgPullRequestScore)} average per pull request`
        }
      />
      {/* The only number on the page denominated in work rather than in counts. It is what
          the reader takes to a planning meeting. */}
      <StatCard
        label="Open effort"
        value={formatEffort(data.openEffortMinutes)}
        hint="Estimated, to clear every open finding"
      />
    </div>
  );
}

/**
 * Quality and security over time. Two series, not three.
 *
 * `overallScore` is the weighted average of the four dimensions, so plotting it beside two
 * of them draws the same movement twice on one axis - and the current value is already a
 * tile above. The scale is pinned to 0-100 because these are scores: letting the axis
 * fit the data would render a three-point drift as a collapse.
 */
function ScoreHistory({ data }: { data: RepositoryAnalyticsResponse }) {
  const history = data.scoreHistory;

  return (
    <LineChart
      label={`Quality and security scores for ${data.fullName} over time`}
      labels={history.map((point) => formatShortDate(point.at))}
      series={[
        {
          key: 'qualityScore',
          label: 'Quality',
          values: history.map((point) => point.qualityScore),
          color: CATEGORY_TONE.QUALITY.css,
        },
        {
          key: 'securityScore',
          label: 'Security',
          values: history.map((point) => point.securityScore),
          color: CATEGORY_TONE.SECURITY.css,
        },
      ]}
      min={0}
      max={100}
      height={260}
      xTitle="Analysis"
      valueTitle="Score"
      valueFormat={formatScore}
      emptyMessage="No completed analyses yet. Scores appear once a review finishes."
    />
  );
}

/**
 * The four dimensions as a shape, overlaid on the fleet.
 *
 * A radar earns its plot area only when two shapes are compared - one series on four axes
 * is a bar chart drawn in a circle. The second series is the mean of the other
 * repositories, which is the question a reader actually arrives with: is this one worse
 * than the rest, or are we all like this?
 */
function Profile({ data }: { data: RepositoryAnalyticsResponse }) {
  const repositories = useQuery({ queryKey: qk.repositories.list(), queryFn: repositoriesApi.list });
  const fleet = fleetAverage(repositories.data ?? [], data.repositoryId);

  const series: RadarSeries[] = [
    {
      key: 'repository',
      label: data.fullName,
      values: dimensionValues(data, DETAIL_DIMENSIONS).map((dimension) => dimension.value),
      color: chartColor(0),
    },
  ];

  if (fleet) {
    series.push({ key: 'fleet', label: 'Other repositories', values: fleet, color: chartColor(1) });
  }

  return (
    <RadarChart
      label={`${data.fullName} scored across four dimensions, against the average of the other repositories`}
      axes={DETAIL_DIMENSIONS.map((dimension) => dimension.label)}
      series={series}
      size={240}
      valueFormat={formatScore}
      dimensionTitle="Dimension"
      emptyMessage="Not scored yet."
    />
  );
}

/**
 * The mean of every *other* repository's scores, per dimension.
 *
 * The subject is excluded on purpose: an average that includes the repository being
 * measured drags itself toward that repository's own value, and with three connected that
 * is most of the comparison gone.
 *
 * `null` when nothing else has been scored, so the radar draws one shape rather than the
 * same shape twice.
 */
function fleetAverage(
  repositories: readonly RepositoryResponse[],
  exclude: Uuid,
): (number | null)[] | null {
  const others = repositories.filter((repository) => repository.id !== exclude);
  if (others.length === 0) {
    return null;
  }

  const values = DETAIL_DIMENSIONS.map((dimension) => {
    const scored = others
      .map((repository) => scoresOf(repository)[dimension.key])
      .filter((score): score is number => score != null);
    return scored.length === 0
      ? null
      : scored.reduce((sum, score) => sum + score, 0) / scored.length;
  });

  return values.some((value) => value != null) ? values : null;
}

/**
 * A repository's scores under the dimension keys.
 *
 * `RepositoryResponse` calls quality `codeQualityScore` and the analytics DTO calls it
 * `qualityScore`, so one of the two has to be translated before `DETAIL_DIMENSIONS` can
 * index it.
 */
function scoresOf(repository: RepositoryResponse): Record<ScoreDimension['key'], number | undefined> {
  return {
    overallScore: repository.overallScore,
    qualityScore: repository.codeQualityScore,
    securityScore: repository.securityScore,
    performanceScore: repository.performanceScore,
    maintainabilityScore: repository.maintainabilityScore,
  };
}
