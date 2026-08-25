import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery } from '@tanstack/react-query';

import { WriteGate } from '../auth/RoleGate';
import { Badge, CategoryBadge, FindingStatusBadge, SeverityBadge } from '../components/ui/Badge';
import { Button } from '../components/ui/Button';
import {
  Card,
  CardBody,
  CardBodyFlush,
  CardFooter,
  CardHeader,
  SectionHeading,
} from '../components/ui/Card';
import { DiffView } from '../components/ui/Code';
import { FilterSelect, Select } from '../components/ui/Field';
import { Pagination } from '../components/ui/Pagination';
import { ScoreGrid } from '../components/ui/Score';
import {
  EmptyState,
  LoadingPanel,
  QueryState,
  SkeletonRows,
  Spinner,
} from '../components/ui/States';
import { useToast } from '../components/ui/useToast';
import { pullRequestsApi, reviewsApi } from '../lib/api';
import type { ReviewFindingParams } from '../lib/api';
import { cn } from '../lib/cn';
import { ApiError } from '../lib/http';
import {
  fileName,
  formatConfidence,
  formatDateTime,
  formatDiffStat,
  formatDuration,
  formatEffort,
  formatRelative,
  humanizeEnum,
} from '../lib/format';
import { invalidateAnalysis, qk, queryClient } from '../lib/queryClient';
import {
  ANALYSIS_STATUS_TONE,
  FILE_CHANGE_LETTER,
  FILE_CHANGE_TONE,
  PR_STATE_TONE,
  TRIGGER_LABEL,
  VERDICT_LABEL,
  VERDICT_TONE,
  isRunning,
} from '../lib/scores';
import {
  FINDING_CATEGORIES,
  FINDING_STATUSES,
  SEVERITIES,
  type CodeReviewResponse,
  type FindingCategory,
  type FindingStatus,
  type PullRequestResponse,
  type ReviewFindingResponse,
  type Severity,
  type Uuid,
} from '../types/api';

/**
 * One pull request: its metadata, its latest review, its findings and its files.
 *
 * Two queries, deliberately separate. A pull request exists whether or not it has been
 * analysed, and `/reviews/pull-requests/{id}/latest` answers 404 for the un-analysed
 * case - which is a state to render, not an error to report. Folding them into one
 * request would make "no review yet" indistinguishable from "the pull request is gone".
 */
export function PullRequestDetail() {
  const { id } = useParams<{ id: string }>();

  const pull = useQuery({
    queryKey: qk.pullRequests.detail(id ?? ''),
    queryFn: () => pullRequestsApi.get(id ?? ''),
    enabled: Boolean(id),
  });

  const review = useQuery({
    queryKey: qk.reviews.latest(id ?? ''),
    queryFn: () => reviewsApi.latestForPullRequest(id ?? ''),
    enabled: Boolean(id),
    // A 404 here means "never analysed", so it must not be retried and must not be
    // thrown away either - the page reads `error` to tell that apart from a real fault.
    retry: (attempt, error) => !(error instanceof ApiError && error.status === 404) && attempt < 2,
    /**
     * Polls only while the analysis is actually running.
     *
     * A fixed interval would keep hitting the API for the lifetime of the tab. The
     * predicate reads the last response, so the polling stops by itself the moment the
     * worker writes COMPLETED - no timers to cancel and nothing left running.
     */
    refetchInterval: (query) => (query.state.data && isRunning(query.state.data.status) ? 4000 : false),
  });

  if (!id) {
    return <EmptyState title="No pull request" description="This link is missing a pull request id." />;
  }

  const missing = review.error instanceof ApiError && review.error.status === 404;

  return (
    <div className="space-y-5">
      <QueryState query={pull} skeleton={<LoadingPanel label="Loading pull request…" />}>
        {(data) => (
          <>
            <Header pull={data} />

            {missing ? (
              <NotAnalysed pullRequestId={data.id} />
            ) : (
              <QueryState query={review} skeleton={<LoadingPanel label="Loading review…" />}>
                {(latest) => <Review pull={data} review={latest} />}
              </QueryState>
            )}
          </>
        )}
      </QueryState>
    </div>
  );
}

function Header({ pull }: { pull: PullRequestResponse }) {
  return (
    <SectionHeading
      title={pull.title}
      subtitle={
        <span className="flex flex-wrap items-center gap-2">
          <span className="text-ink-3">
            {pull.repositoryFullName} #{pull.number}
          </span>
          <Badge tone={PR_STATE_TONE[pull.state]}>{humanizeEnum(pull.state)}</Badge>
          {pull.authorLogin ? <span>{pull.authorLogin}</span> : null}
          <span className="font-mono text-xs">{formatDiffStat(pull.additions, pull.deletions)}</span>
          {pull.headBranch && pull.baseBranch ? (
            <span className="text-ink-3">
              {pull.headBranch} → {pull.baseBranch}
            </span>
          ) : null}
          {pull.htmlUrl ? (
            <a
              href={pull.htmlUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="text-brand-bright transition-colors hover:text-ink"
            >
              View on GitHub
            </a>
          ) : null}
        </span>
      }
      actions={<Analyze pullRequestId={pull.id} />}
    />
  );
}

/**
 * Queue an analysis.
 *
 * The endpoint answers 202 and returns immediately - the work happens on a worker
 * thread. So this reports "queued" rather than "done", and invalidates the review query
 * so the polling above picks the run up on its next tick.
 */
function Analyze({ pullRequestId }: { pullRequestId: Uuid }) {
  const toast = useToast();

  const analyze = useMutation({
    mutationFn: () => pullRequestsApi.analyze(pullRequestId),
    onSuccess: async () => {
      toast.info('Analysis queued', 'The review appears here when the worker finishes.');
      await queryClient.invalidateQueries({ queryKey: qk.reviews.latest(pullRequestId) });
    },
    onError: (error) => toast.error(error, 'Could not queue the analysis'),
  });

  return (
    <WriteGate fallback={<span className="text-xs text-ink-3">Read-only access</span>}>
      <Button size="sm" variant="primary" loading={analyze.isPending} onClick={() => analyze.mutate()}>
        Re-analyse
      </Button>
    </WriteGate>
  );
}

/** The 404 state, phrased as what it is: nothing has run yet. */
function NotAnalysed({ pullRequestId }: { pullRequestId: Uuid }) {
  return (
    <EmptyState
      title="Not analysed yet"
      description="No review has run for this pull request. Queue one and the scores, findings and files appear here."
      action={<Analyze pullRequestId={pullRequestId} />}
    />
  );
}

/**
 * The review: scores, the AI verdict, and the run's own metadata.
 *
 * A FAILED run still renders - its `errorMessage` is the single most useful thing on the
 * page when analysis is broken, and hiding it behind an empty state is how "it just
 * doesn't work" gets reported instead of the actual cause.
 */
function Review({ pull, review }: { pull: PullRequestResponse; review: CodeReviewResponse }) {
  const running = isRunning(review.status);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2 text-xs text-ink-2">
        <Badge tone={ANALYSIS_STATUS_TONE[review.status]} dot>
          {humanizeEnum(review.status)}
        </Badge>
        {running ? <Spinner label="Analysis in progress" /> : null}
        <span>{TRIGGER_LABEL[review.triggerSource]}</span>
        {review.triggeredByName ? <span>by {review.triggeredByName}</span> : null}
        <span title={formatDateTime(review.createdAt)}>{formatRelative(review.createdAt)}</span>
        {review.durationMs == null ? null : <span>in {formatDuration(review.durationMs)}</span>}
        <span>
          {review.filesAnalyzed} files · {review.linesAnalyzed} lines
        </span>
      </div>

      {review.errorMessage ? (
        <Card className="border-bad/40 bg-bad/5">
          <CardBody>
            <p className="text-sm font-semibold text-bad">Analysis failed</p>
            {/* Verbatim. This is the backend's own message, and paraphrasing the one
                string that names the cause is how a stack trace becomes "an error". */}
            <p className="mt-1 font-mono text-xs break-words text-ink-2">{review.errorMessage}</p>
          </CardBody>
        </Card>
      ) : null}

      <div className="grid gap-4 xl:grid-cols-3">
        <Card className="xl:col-span-2">
          <CardHeader
            title="Scores"
            subtitle={review.summary ?? `Across ${review.filesAnalyzed} changed files`}
          />
          <CardBody>
            <ScoreGrid review={review} variant="rings" />
          </CardBody>
        </Card>

        <AiVerdict review={review} />
      </div>

      <Findings reviewId={review.id} counts={review} />
      <ChangedFiles pullRequestId={pull.id} />
    </div>
  );
}

/**
 * What the AI reviewer concluded.
 *
 * Absent when no AI review ran, which is a legitimate state - the static rules produce
 * a full set of findings on their own, and in demo mode the mock provider fills this in.
 * The verdict is a recommendation and says so; nothing in DevFlow merges anything.
 */
function AiVerdict({ review }: { review: CodeReviewResponse }) {
  const ai = review.aiReview;

  if (!ai) {
    return (
      <Card>
        <CardHeader title="AI review" />
        <CardBody>
          <p className="text-sm text-ink-2">No AI review for this run.</p>
        </CardBody>
      </Card>
    );
  }

  return (
    <Card>
      <CardHeader
        title="AI review"
        subtitle={ai.model ? `${ai.provider} · ${ai.model}` : ai.provider}
        actions={
          ai.verdict ? <Badge tone={VERDICT_TONE[ai.verdict]}>{VERDICT_LABEL[ai.verdict]}</Badge> : null
        }
      />
      <CardBody className="space-y-4">
        {ai.summary ? <p className="text-sm leading-relaxed text-ink-2">{ai.summary}</p> : null}

        <Points title="Strengths" items={ai.strengths} tone="text-good" />
        <Points title="Concerns" items={ai.concerns} tone="text-warn" />
        <Points title="Recommendations" items={ai.recommendations} tone="text-ink-2" />

        <p className="text-xs text-ink-3">
          Confidence {formatConfidence(ai.confidence)}
          {ai.latencyMs == null ? '' : ` · ${formatDuration(ai.latencyMs)}`}
        </p>
      </CardBody>
    </Card>
  );
}

function Points({ title, items, tone }: { title: string; items?: string[]; tone: string }) {
  if (!items || items.length === 0) {
    return null;
  }

  return (
    <div>
      <p className="text-xs font-semibold tracking-wide text-ink-3 uppercase">{title}</p>
      <ul className="mt-1.5 space-y-1">
        {items.map((item) => (
          <li key={item} className="flex gap-2 text-sm text-ink-2">
            <span className={tone} aria-hidden="true">
              •
            </span>
            <span className="min-w-0">{item}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}

/**
 * Every finding the run produced, filterable and triageable in place.
 *
 * Paged rather than scrolled. A large pull request produces a few hundred findings, and
 * a list that long is not read - it is abandoned. The severity filter is the one that
 * matters, so it comes first and defaults to everything: hiding INFO by default would
 * make the counts on the card above disagree with the rows below it.
 */
function Findings({ reviewId, counts }: { reviewId: Uuid; counts: CodeReviewResponse }) {
  const [severity, setSeverity] = useState<Severity | undefined>();
  const [category, setCategory] = useState<FindingCategory | undefined>();
  const [page, setPage] = useState(0);

  const params: ReviewFindingParams = { severity, category, page, size: 20 };
  const findings = useQuery({
    queryKey: qk.reviews.findings(reviewId, params),
    queryFn: () => reviewsApi.findings(reviewId, params),
  });

  return (
    <Card>
      <CardHeader
        title="Findings"
        subtitle={`${counts.findingsCount} in this review · ${counts.securityFindingsCount} security`}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <FilterSelect
              label="Severity"
              allLabel="All severities"
              value={severity}
              onChange={(value) => {
                setSeverity(value);
                setPage(0);
              }}
              options={SEVERITIES}
              format={humanizeEnum}
            />
            <FilterSelect
              label="Category"
              allLabel="All categories"
              value={category}
              onChange={(value) => {
                setCategory(value);
                setPage(0);
              }}
              options={FINDING_CATEGORIES}
              format={humanizeEnum}
            />
          </div>
        }
      />
      <CardBodyFlush>
        <QueryState query={findings} skeleton={<SkeletonRows rows={6} className="p-4" />}>
          {(result) =>
            result.content.length === 0 ? (
              <EmptyState
                title="Nothing to show"
                description={
                  counts.findingsCount === 0
                    ? 'This review found no problems.'
                    : 'No findings match these filters.'
                }
              />
            ) : (
              <ul className="divide-y divide-line">
                {result.content.map((finding) => (
                  <FindingRow key={finding.id} finding={finding} />
                ))}
              </ul>
            )
          }
        </QueryState>
      </CardBodyFlush>
      {findings.data ? (
        <CardFooter>
          <Pagination meta={findings.data} onPage={setPage} unit="findings" className="w-full" />
        </CardFooter>
      ) : null}
    </Card>
  );
}

function FindingRow({ finding }: { finding: ReviewFindingResponse }) {
  return (
    <li className="px-4 py-3">
      <div className="flex flex-wrap items-center gap-2">
        <SeverityBadge severity={finding.severity} />
        <CategoryBadge category={finding.category} />
        <Link
          to={`/reviews/findings/${finding.id}`}
          className="min-w-0 flex-1 truncate text-sm font-medium text-ink transition-colors hover:text-brand-bright"
        >
          {finding.title}
        </Link>
        <Triage finding={finding} />
      </div>

      <p className="mt-1 text-xs text-ink-2">{finding.message}</p>

      <p className="mt-1 flex flex-wrap items-center gap-2 font-mono text-[11px] text-ink-3">
        {finding.filePath ? (
          <span title={finding.filePath}>
            {fileName(finding.filePath)}
            {finding.startLine == null ? '' : `:${finding.startLine}`}
          </span>
        ) : null}
        <span>{finding.ruleId}</span>
        {finding.estimatedEffortMinutes == null ? null : (
          <span>{formatEffort(finding.estimatedEffortMinutes)} to fix</span>
        )}
      </p>
    </li>
  );
}

/**
 * A human's verdict on one finding.
 *
 * A select rather than an Acknowledge/Dismiss pair, because there are five statuses and
 * FALSE_POSITIVE is not a dismissal - it is a statement about the rule, and the metrics
 * count it differently. Every change invalidates the analysis queries, since the same
 * finding is counted on the dashboard, the security page and the team metrics.
 */
function Triage({ finding }: { finding: ReviewFindingResponse }) {
  const toast = useToast();

  const update = useMutation({
    mutationFn: (status: FindingStatus) => reviewsApi.updateFindingStatus(finding.id, status),
    onSuccess: async (updated) => {
      toast.success(`Marked ${humanizeEnum(updated.status).toLowerCase()}`);
      await invalidateAnalysis();
    },
    onError: (error) => toast.error(error, 'Could not update that finding'),
  });

  return (
    <WriteGate fallback={<FindingStatusBadge status={finding.status} />}>
      <Select
        aria-label={`Status for ${finding.title}`}
        value={finding.status}
        disabled={update.isPending}
        onChange={(event) => update.mutate(event.target.value as FindingStatus)}
        className="w-auto"
      >
        {FINDING_STATUSES.map((status) => (
          <option key={status} value={status}>
            {humanizeEnum(status)}
          </option>
        ))}
      </Select>
    </WriteGate>
  );
}

/**
 * The changed files, with the diff one click away.
 *
 * The list endpoint returns metadata only - no patch and no file contents - so opening
 * a file fetches that one file. A pull request touching sixty files would otherwise ship
 * sixty diffs to render three.
 */
function ChangedFiles({ pullRequestId }: { pullRequestId: Uuid }) {
  const [openFile, setOpenFile] = useState<Uuid | null>(null);
  const files = useQuery({
    queryKey: qk.pullRequests.files(pullRequestId),
    queryFn: () => pullRequestsApi.files(pullRequestId),
  });

  return (
    <Card>
      <CardHeader title="Changed files" subtitle="Metadata only until you open one" />
      <CardBodyFlush>
        <QueryState query={files} skeleton={<SkeletonRows rows={5} className="p-4" />}>
          {(list) =>
            list.length === 0 ? (
              <EmptyState title="No files" description="Sync this pull request to import its files." />
            ) : (
              <ul className="divide-y divide-line">
                {list.map((file) => (
                  <li key={file.id}>
                    <button
                      type="button"
                      aria-expanded={openFile === file.id}
                      onClick={() => setOpenFile((current) => (current === file.id ? null : file.id))}
                      className="flex w-full items-center gap-3 px-4 py-2.5 text-left transition-colors hover:bg-raised"
                    >
                      <span
                        className={cn(
                          'size-5 shrink-0 rounded text-center font-mono text-[11px] leading-5 font-semibold',
                          FILE_CHANGE_TONE[file.changeType].pill,
                        )}
                        title={humanizeEnum(file.changeType)}
                      >
                        {FILE_CHANGE_LETTER[file.changeType]}
                      </span>
                      <span className="min-w-0 flex-1 truncate font-mono text-xs text-ink-2">
                        {file.filePath}
                      </span>
                      {file.analyzed ? null : (
                        <span className="shrink-0 text-[11px] text-ink-3">Not analysed</span>
                      )}
                      <span className="shrink-0 font-mono text-[11px] whitespace-nowrap text-ink-3">
                        {formatDiffStat(file.additions, file.deletions)}
                      </span>
                    </button>

                    {openFile === file.id ? <FileDiff pullRequestId={pullRequestId} fileId={file.id} /> : null}
                  </li>
                ))}
              </ul>
            )
          }
        </QueryState>
      </CardBodyFlush>
    </Card>
  );
}

/** One file's patch, fetched when it is opened and cached after that. */
function FileDiff({ pullRequestId, fileId }: { pullRequestId: Uuid; fileId: Uuid }) {
  const file = useQuery({
    queryKey: qk.pullRequests.file(pullRequestId, fileId),
    queryFn: () => pullRequestsApi.file(pullRequestId, fileId),
  });

  return (
    <div className="px-4 pb-3">
      <QueryState query={file} skeleton={<LoadingPanel label="Loading diff…" />}>
        {(data) =>
          data.patch ? (
            <DiffView patch={data.patch} />
          ) : (
            <p className="py-2 text-xs text-ink-3">
              No diff for this file. Binary files and very large changes carry no patch.
            </p>
          )
        }
      </QueryState>
    </div>
  );
}
