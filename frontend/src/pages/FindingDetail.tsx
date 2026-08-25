import type { ReactNode } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery } from '@tanstack/react-query';

import { WriteGate } from '../auth/RoleGate';
import { CategoryBadge, FindingStatusBadge, SeverityBadge } from '../components/ui/Badge';
import { Card, CardBody, CardHeader, SectionHeading } from '../components/ui/Card';
import { CodeBlock, InlineCode } from '../components/ui/Code';
import { Select } from '../components/ui/Field';
import { EmptyState, LoadingPanel, QueryState } from '../components/ui/States';
import { useToast } from '../components/ui/useToast';
import { reviewsApi } from '../lib/api';
import {
  formatConfidence,
  formatDateTime,
  formatEffort,
  formatRelative,
  humanizeEnum,
} from '../lib/format';
import { invalidateAnalysis, qk } from '../lib/queryClient';
import { FINDING_STATUSES, type FindingStatus, type ReviewFindingResponse } from '../types/api';

/**
 * One finding, on its own page.
 *
 * Reached from a review, a security list, or a pasted link - which is why the endpoint
 * behind it returns the owning pull request and repository. Everything here is one
 * request; a finding is a single row plus whatever the AI layer added to it.
 */
export function FindingDetail() {
  const { id } = useParams<{ id: string }>();

  const finding = useQuery({
    queryKey: qk.reviews.finding(id ?? ''),
    queryFn: () => reviewsApi.finding(id ?? ''),
    enabled: Boolean(id),
  });

  if (!id) {
    return <EmptyState title="No finding" description="This link is missing a finding id." />;
  }

  return (
    <div className="space-y-5">
      <QueryState query={finding} skeleton={<LoadingPanel label="Loading finding…" />}>
        {(data) => (
          <>
            <Header finding={data} />

            <div className="grid gap-4 xl:grid-cols-3">
              <div className="space-y-4 xl:col-span-2">
                <Problem finding={data} />
                <Snippet finding={data} />
                <AiHelp finding={data} />
              </div>

              <Facts finding={data} />
            </div>
          </>
        )}
      </QueryState>
    </div>
  );
}

function Header({ finding }: { finding: ReviewFindingResponse }) {
  return (
    <SectionHeading
      title={finding.title}
      subtitle={
        <span className="flex flex-wrap items-center gap-2">
          <SeverityBadge severity={finding.severity} />
          <CategoryBadge category={finding.category} />

          {/* The way back. A finding reached from a bookmark is otherwise a dead end -
              the reader can see what is wrong and has nowhere to go to fix it. */}
          {finding.pullRequestId ? (
            <Link
              to={`/pull-requests/${finding.pullRequestId}`}
              className="text-brand-bright transition-colors hover:text-ink"
            >
              {finding.repositoryFullName ?? 'Pull request'}
              {finding.pullRequestNumber == null ? '' : ` #${finding.pullRequestNumber}`}
            </Link>
          ) : null}

          <span title={formatDateTime(finding.createdAt)}>Found {formatRelative(finding.createdAt)}</span>
        </span>
      }
      actions={<Triage finding={finding} />}
    />
  );
}

/**
 * The status control, or the status.
 *
 * The same five-way select as the review page, for the same reason: FALSE_POSITIVE is a
 * statement about the rule rather than a dismissal, and collapsing the five into an
 * ignore button loses the distinction the metrics depend on. A VIEWER sees the badge.
 */
function Triage({ finding }: { finding: ReviewFindingResponse }) {
  const toast = useToast();

  const update = useMutation({
    mutationFn: (status: FindingStatus) => reviewsApi.updateFindingStatus(finding.id, status),
    onSuccess: async (updated) => {
      toast.success(`Marked ${humanizeEnum(updated.status).toLowerCase()}`);
      // Prefix-matches ['reviews'], so this page's own query refetches too and the
      // select stops disagreeing with the badge beside it.
      await invalidateAnalysis();
    },
    onError: (error) => toast.error(error, 'Could not update that finding'),
  });

  return (
    <WriteGate fallback={<FindingStatusBadge status={finding.status} />}>
      <Select
        aria-label="Finding status"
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

/** What is wrong, then what to do about it - in that order, and never merged. */
function Problem({ finding }: { finding: ReviewFindingResponse }) {
  return (
    <Card>
      <CardHeader title="The problem" subtitle={finding.ruleId} />
      <CardBody className="space-y-4">
        <p className="text-sm leading-relaxed text-ink-2">{finding.message}</p>

        {finding.suggestion ? (
          <div className="rounded-lg border border-line bg-canvas p-3">
            <p className="text-xs font-semibold tracking-wide text-ink-3 uppercase">Suggested fix</p>
            <p className="mt-1.5 text-sm leading-relaxed text-ink-2">{finding.suggestion}</p>
          </div>
        ) : null}
      </CardBody>
    </Card>
  );
}

/**
 * The code, with the finding's own lines marked.
 *
 * `CodeBlock` takes the absolute line range and highlights it, so the reader is not left
 * counting rows to find line 214. Absent when the rule fired on something with no
 * snippet to show - a missing file, a project-wide check.
 */
function Snippet({ finding }: { finding: ReviewFindingResponse }) {
  if (!finding.codeSnippet) {
    return null;
  }

  return (
    <Card>
      <CardHeader
        title="Code"
        subtitle={finding.filePath ? lineRange(finding) : undefined}
      />
      <CardBody>
        <CodeBlock
          code={finding.codeSnippet}
          firstLine={finding.startLine ?? 1}
          highlightFrom={finding.startLine}
          highlightTo={finding.endLine}
        />
      </CardBody>
    </Card>
  );
}

/** "src/main/java/Foo.java:214" or ":214-238". The subtitle of the code card. */
function lineRange(finding: ReviewFindingResponse): string {
  const path = finding.filePath ?? '';
  if (finding.startLine == null) {
    return path;
  }
  if (finding.endLine == null || finding.endLine === finding.startLine) {
    return `${path}:${finding.startLine}`;
  }
  return `${path}:${finding.startLine}-${finding.endLine}`;
}

/**
 * What the AI reviewer added, if anything.
 *
 * Absent for most findings, and that is the normal case rather than a degraded one - the
 * static rules produce the finding, its message and its suggestion on their own. The
 * whole card disappears rather than showing two empty headings.
 */
function AiHelp({ finding }: { finding: ReviewFindingResponse }) {
  if (!finding.aiExplanation && !finding.aiSuggestedFix) {
    return null;
  }

  return (
    <Card>
      <CardHeader
        title="AI notes"
        subtitle={
          finding.aiConfidence == null ? undefined : `Confidence ${formatConfidence(finding.aiConfidence)}`
        }
      />
      <CardBody className="space-y-4">
        {finding.aiExplanation ? (
          <div>
            <p className="text-xs font-semibold tracking-wide text-ink-3 uppercase">Why this matters</p>
            <p className="mt-1.5 text-sm leading-relaxed text-ink-2">{finding.aiExplanation}</p>
          </div>
        ) : null}

        {finding.aiSuggestedFix ? (
          <div>
            <p className="text-xs font-semibold tracking-wide text-ink-3 uppercase">Suggested change</p>
            {/* A code block, not a paragraph. The model returns a fragment to paste, and
                reflowing it as prose destroys the one property that makes it useful. */}
            <CodeBlock code={finding.aiSuggestedFix} className="mt-1.5" maxHeight="16rem" />
          </div>
        ) : null}
      </CardBody>
    </Card>
  );
}

/**
 * The reference card: only what the header does not already show.
 *
 * Severity, category and status are deliberately absent - they are badges at the top of
 * the page, and a details table that restates them is padding the reader has to scan
 * past to reach the rule id.
 */
function Facts({ finding }: { finding: ReviewFindingResponse }) {
  return (
    <Card>
      <CardHeader title="Details" />
      <CardBody>
        <dl className="space-y-3 text-sm">
          <Fact label="Rule">
            <InlineCode>{finding.ruleId}</InlineCode>
          </Fact>
          {finding.confidence == null ? null : (
            <Fact label="Confidence">{formatConfidence(finding.confidence)}</Fact>
          )}
          {finding.estimatedEffortMinutes == null ? null : (
            <Fact label="Effort to fix">{formatEffort(finding.estimatedEffortMinutes)}</Fact>
          )}
          {finding.filePath ? (
            <Fact label="File">
              <span className="font-mono text-xs break-all" title={finding.filePath}>
                {lineRange(finding)}
              </span>
            </Fact>
          ) : null}
        </dl>
      </CardBody>
    </Card>
  );
}

function Fact({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex items-baseline justify-between gap-3">
      <dt className="shrink-0 text-ink-2">{label}</dt>
      <dd className="min-w-0 text-right font-medium text-ink">{children}</dd>
    </div>
  );
}
