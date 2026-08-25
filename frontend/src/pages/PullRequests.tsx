import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';

import { Badge } from '../components/ui/Badge';
import { Card, CardBodyFlush, SectionHeading } from '../components/ui/Card';
import { FilterSelect } from '../components/ui/Field';
import { Pagination } from '../components/ui/Pagination';
import { ScoreCell } from '../components/ui/Score';
import { TBody, TD, TH, THead, TR, Table, TableEmpty } from '../components/ui/Table';
import { QueryState, SkeletonRows } from '../components/ui/States';
import { pullRequestsApi, repositoriesApi } from '../lib/api';
import type { PullRequestListParams } from '../lib/api';
import { DASH, countOf, formatDiffStat, formatRelative, humanizeEnum } from '../lib/format';
import { qk } from '../lib/queryClient';
import { PR_STATE_TONE, SEVERITY_TONE } from '../lib/scores';
import { PULL_REQUEST_STATES, type PullRequestState, type Uuid } from '../types/api';

const PAGE_SIZE = 20;

/**
 * Every pull request DevFlow has imported.
 *
 * Opens filtered to OPEN rather than to everything. The unfiltered list is dominated by
 * merged work nobody can act on, and the reason to be on this screen is to find the
 * change that still needs a review.
 */
export function PullRequests() {
  const [state, setState] = useState<PullRequestState | undefined>('OPEN');
  const [repositoryId, setRepositoryId] = useState<Uuid | undefined>();
  const [page, setPage] = useState(0);

  const params: PullRequestListParams = { state, repositoryId, page, size: PAGE_SIZE };

  const pulls = useQuery({
    queryKey: qk.pullRequests.list(params),
    queryFn: () => pullRequestsApi.list(params),
  });

  // Named so the filters read as one thing: changing a filter always returns to the
  // first page. Staying on page 4 of a list that now has two pages shows an empty
  // table, and the reader blames the filter.
  const filter = <T,>(set: (value: T) => void) => (value: T) => {
    set(value);
    setPage(0);
  };

  return (
    <div className="space-y-4">
      <SectionHeading
        title="Pull requests"
        subtitle={pulls.data ? `${countOf(pulls.data.totalElements, 'pull request')} match` : 'Across all repositories'}
      />

      {/* One filter row above the table, not a control per column. Filters that live
          inside the thing they filter make the reader hunt for what is applied. */}
      <div className="flex flex-wrap items-center gap-2">
        <FilterSelect
          label="State"
          allLabel="All states"
          value={state}
          onChange={filter(setState)}
          options={PULL_REQUEST_STATES}
          format={humanizeEnum}
        />
        <RepositoryFilter value={repositoryId} onChange={filter(setRepositoryId)} />
      </div>

      <Card>
        <CardBodyFlush>
          <QueryState query={pulls} skeleton={<SkeletonRows rows={8} className="p-4" />}>
            {(result) => (
              <Table>
                <THead>
                  <TR>
                    <TH>Pull request</TH>
                    <TH>Author</TH>
                    <TH>State</TH>
                    <TH align="right">Diff</TH>
                    <TH align="right">Findings</TH>
                    <TH align="right">Score</TH>
                    <TH align="right">Opened</TH>
                  </TR>
                </THead>
                <TBody>
                  {result.content.length === 0 ? (
                    <TableEmpty colSpan={7}>
                      No pull requests match these filters.
                    </TableEmpty>
                  ) : (
                    result.content.map((pull) => (
                      <TR key={pull.id} interactive>
                        <TD>
                          <Link to={`/pull-requests/${pull.id}`} className="block min-w-0">
                            <span className="block truncate font-medium text-ink">{pull.title}</span>
                            <span className="block truncate text-xs text-ink-3">
                              {pull.repositoryFullName} #{pull.number}
                            </span>
                          </Link>
                        </TD>
                        <TD className="whitespace-nowrap text-sm">{pull.authorLogin ?? DASH}</TD>
                        <TD>
                          <Badge tone={PR_STATE_TONE[pull.state]}>{humanizeEnum(pull.state)}</Badge>
                        </TD>
                        {/* Monospace so the +/- columns line up down the page; a
                            proportional font makes "+9 / -1" and "+1099 / -12" the
                            same width and neither readable. */}
                        <TD align="right" className="font-mono text-xs whitespace-nowrap">
                          {formatDiffStat(pull.additions, pull.deletions)}
                        </TD>
                        <TD align="right">
                          <FindingsCell pull={pull} />
                        </TD>
                        <TD align="right">
                          <ScoreCell score={pull.overallScore} className="items-end" />
                        </TD>
                        <TD align="right" className="whitespace-nowrap text-xs">
                          {pull.openedAt ? formatRelative(pull.openedAt) : DASH}
                        </TD>
                      </TR>
                    ))
                  )}
                </TBody>
              </Table>
            )}
          </QueryState>
        </CardBodyFlush>
      </Card>

      {pulls.data ? (
        <Pagination meta={pulls.data} onPage={setPage} unit="pull requests" />
      ) : null}
    </div>
  );
}

/**
 * The blocking count, or the total, or nothing.
 *
 * Three states rather than one number, because "14 findings" and "14 findings, 3 of
 * which block the merge" call for different actions and the second is the whole point
 * of the column.
 */
function FindingsCell({
  pull,
}: {
  pull: { findingsCount: number; criticalFindingsCount: number; highFindingsCount: number };
}) {
  const blocking = pull.criticalFindingsCount + pull.highFindingsCount;

  if (pull.findingsCount === 0) {
    return <span className="text-xs text-ink-3">None</span>;
  }

  return (
    <span className="inline-flex items-center justify-end gap-2">
      {blocking > 0 ? <Badge tone={SEVERITY_TONE.CRITICAL}>{blocking}</Badge> : null}
      <span className="text-sm text-ink">{pull.findingsCount}</span>
    </span>
  );
}

/**
 * Filter by repository, by name.
 *
 * The API takes an id and nobody knows their repository by uuid, so the options carry
 * ids and the labels come from the repository list this page already has cached.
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

  // Nothing to choose between while the list is loading, or when there is one
  // repository - a filter with a single option is a decoration.
  if (list.length < 2) {
    return null;
  }

  const names = new Map(list.map((repository) => [repository.id, repository.fullName]));

  return (
    <FilterSelect
      label="Repository"
      allLabel="All repositories"
      value={value}
      onChange={onChange}
      options={list.map((repository) => repository.id)}
      format={(id) => names.get(id) ?? id}
    />
  );
}
