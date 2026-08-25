import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';

import { AnalysisStatusBadge, Badge } from '../components/ui/Badge';
import { Card, CardBodyFlush, SectionHeading } from '../components/ui/Card';
import { Select } from '../components/ui/Field';
import { Pagination } from '../components/ui/Pagination';
import { ScoreCell } from '../components/ui/Score';
import { EmptyState, QueryState, SkeletonRows } from '../components/ui/States';
import { TBody, TD, TH, THead, TR, Table, TableEmpty } from '../components/ui/Table';
import { repositoriesApi, reviewsApi } from '../lib/api';
import { formatDuration, formatRelative } from '../lib/format';
import { qk } from '../lib/queryClient';
import { SEVERITY_TONE, TRIGGER_LABEL } from '../lib/scores';
import type { CodeReviewResponse, RepositoryResponse, Uuid } from '../types/api';

const PAGE_SIZE = 20;

/**
 * Every analysis run, one repository at a time.
 *
 * The repository is not a filter here, it is the subject: `GET /api/reviews` takes
 * `repositoryId` as a required parameter, because a global list of runs across every
 * repository is a report nobody asked for and a full table scan to produce. So this page
 * picks a repository first and says so, rather than showing an empty table until someone
 * discovers the dropdown.
 */
export function CodeReviews() {
  const repositories = useQuery({ queryKey: qk.repositories.list(), queryFn: repositoriesApi.list });

  return (
    <div className="space-y-4">
      <SectionHeading title="Code reviews" subtitle="Analysis runs, newest first" />

      <QueryState query={repositories} skeleton={<SkeletonRows rows={6} />}>
        {(list) =>
          list.length === 0 ? (
            <EmptyState
              title="No repositories connected"
              description="Connect a repository and its analysis runs appear here."
              action={
                <Link
                  to="/repositories"
                  className="inline-flex h-9 items-center rounded-lg bg-brand px-4 text-sm font-medium text-white transition-colors hover:bg-brand-deep"
                >
                  Connect a repository
                </Link>
              }
            />
          ) : (
            <Runs repositories={list} />
          )
        }
      </QueryState>
    </div>
  );
}

/**
 * The run table for the selected repository.
 *
 * Its own component so the selected id can be state with a real initial value - the
 * first repository. A `useState(undefined)` plus an effect that fills it in once the
 * list arrives is the same thing with an extra render and a dependency array to get
 * wrong.
 */
function Runs({ repositories }: { repositories: RepositoryResponse[] }) {
  const [repositoryId, setRepositoryId] = useState<Uuid>(repositories[0].id);
  const [page, setPage] = useState(0);

  const params = { page, size: PAGE_SIZE };
  const runs = useQuery({
    queryKey: qk.reviews.forRepository(repositoryId, params),
    queryFn: () => reviewsApi.listForRepository(repositoryId, params),
  });

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2">
        <Select
          aria-label="Repository"
          value={repositoryId}
          onChange={(event) => {
            setRepositoryId(event.target.value);
            setPage(0);
          }}
          className="w-auto min-w-56"
        >
          {repositories.map((repository) => (
            <option key={repository.id} value={repository.id}>
              {repository.fullName}
            </option>
          ))}
        </Select>

        {runs.data ? (
          <span className="text-xs text-ink-3">{runs.data.totalElements} runs</span>
        ) : null}
      </div>

      <Card>
        <CardBodyFlush>
          <QueryState query={runs} skeleton={<SkeletonRows rows={8} className="p-4" />}>
            {(result) => (
              <Table>
                <THead>
                  <TR>
                    <TH>Pull request</TH>
                    <TH>Status</TH>
                    <TH>Trigger</TH>
                    <TH align="right">Findings</TH>
                    <TH align="right">Files</TH>
                    <TH align="right">Score</TH>
                    <TH align="right">Duration</TH>
                    <TH align="right">Run</TH>
                  </TR>
                </THead>
                <TBody>
                  {result.content.length === 0 ? (
                    <TableEmpty colSpan={8}>
                      No analysis has run on this repository yet.
                    </TableEmpty>
                  ) : (
                    result.content.map((run) => <RunRow key={run.id} run={run} />)
                  )}
                </TBody>
              </Table>
            )}
          </QueryState>
        </CardBodyFlush>
      </Card>

      {runs.data ? <Pagination meta={runs.data} onPage={setPage} unit="runs" /> : null}
    </div>
  );
}

function RunRow({ run }: { run: CodeReviewResponse }) {
  const blocking = run.criticalCount + run.highCount;

  return (
    <TR interactive>
      <TD>
        {/* The run has no page of its own - the pull request is where its findings,
            files and AI review are read, so that is where the row goes. */}
        <Link
          to={`/pull-requests/${run.pullRequestId}`}
          className="font-medium text-ink transition-colors hover:text-brand-bright"
        >
          #{run.pullRequestNumber}
        </Link>
      </TD>
      <TD>
        <AnalysisStatusBadge status={run.status} />
      </TD>
      <TD className="text-sm whitespace-nowrap">
        {TRIGGER_LABEL[run.triggerSource]}
        {run.triggeredByName ? <span className="text-ink-3"> · {run.triggeredByName}</span> : null}
      </TD>
      <TD align="right">
        {run.findingsCount === 0 ? (
          <span className="text-xs text-ink-3">None</span>
        ) : (
          <span className="inline-flex items-center justify-end gap-2">
            {/* The number, not a severity label. This is critical + high together, and
                a badge reading "CRITICAL 5" over a count that includes highs is worse
                than no badge at all. */}
            {blocking > 0 ? (
              <Badge tone={SEVERITY_TONE.CRITICAL} title="Critical and high findings">
                {blocking}
              </Badge>
            ) : null}
            <span className="text-sm text-ink">{run.findingsCount}</span>
          </span>
        )}
      </TD>
      <TD align="right" className="text-sm tabular-nums">
        {run.filesAnalyzed}
      </TD>
      <TD align="right">
        <ScoreCell score={run.overallScore} className="items-end" />
      </TD>
      <TD align="right" className="text-xs whitespace-nowrap">
        {formatDuration(run.durationMs)}
      </TD>
      <TD align="right" className="text-xs whitespace-nowrap">
        {formatRelative(run.createdAt)}
      </TD>
    </TR>
  );
}
