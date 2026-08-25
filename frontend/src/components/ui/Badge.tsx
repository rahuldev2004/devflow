import type { ReactNode } from 'react';

import { cn } from '../../lib/cn';
import { humanizeEnum } from '../../lib/format';
import {
  ANALYSIS_STATUS_TONE,
  CATEGORY_TONE,
  FILE_CHANGE_LETTER,
  FILE_CHANGE_TONE,
  FINDING_STATUS_TONE,
  MEMBER_ROLE_TONE,
  PR_STATE_TONE,
  ROLE_TONE,
  SEVERITY_TONE,
  VERDICT_LABEL,
  VERDICT_TONE,
  VISIBILITY_TONE,
  WEBHOOK_STATUS_TONE,
} from '../../lib/scores';
import type { Tone } from '../../lib/scores';
import type {
  AiVerdict,
  AnalysisStatus,
  FileChangeType,
  FindingCategory,
  FindingStatus,
  MemberRole,
  PullRequestState,
  RepositoryVisibility,
  Role,
  Severity,
  WebhookEventStatus,
} from '../../types/api';

/**
 * One badge, and a typed wrapper per enum.
 *
 * The wrappers exist so that no page ever writes `<Badge tone={SEVERITY_TONE[s]}>`
 * itself. That version compiles, and it is also the version where one page forgets
 * `uppercase`, another spells `False positive` as `FALSE_POSITIVE`, and a third
 * looks up the tone by category while displaying the severity.
 */

export function Badge({
  tone,
  dot = false,
  className,
  children,
}: {
  tone: Tone;
  /** A leading filled circle. Reads faster than colour alone at small sizes. */
  dot?: boolean;
  className?: string;
  children: ReactNode;
}) {
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 rounded-md border px-2 py-0.5 text-[11px] leading-5 font-semibold',
        tone.pill,
        className,
      )}
    >
      {dot ? <span className={cn('size-1.5 shrink-0 rounded-full', tone.fill)} aria-hidden="true" /> : null}
      {children}
    </span>
  );
}

/**
 * Severity, optionally with its count: `CRITICAL 3`.
 *
 * Uppercase, unlike every other badge here. Severity is the one value on the page
 * that is meant to interrupt the reader, and the shape of the word does as much of
 * that as the colour - which matters for the eight percent of male readers who will
 * not reliably separate the rose from the amber.
 */
export function SeverityBadge({ severity, count, className }: { severity: Severity; count?: number; className?: string }) {
  return (
    <Badge tone={SEVERITY_TONE[severity]} className={cn('tracking-wide uppercase', className)}>
      {severity}
      {count == null ? null : <span className="tabular-nums opacity-80">{count}</span>}
    </Badge>
  );
}

export function FindingStatusBadge({ status, className }: { status: FindingStatus; className?: string }) {
  return (
    <Badge tone={FINDING_STATUS_TONE[status]} dot className={className}>
      {humanizeEnum(status)}
    </Badge>
  );
}

export function CategoryBadge({ category, className }: { category: FindingCategory; className?: string }) {
  return (
    <Badge tone={CATEGORY_TONE[category]} className={className}>
      {humanizeEnum(category)}
    </Badge>
  );
}

export function PrStateBadge({ state, className }: { state: PullRequestState; className?: string }) {
  return (
    <Badge tone={PR_STATE_TONE[state]} dot className={className}>
      {humanizeEnum(state)}
    </Badge>
  );
}

/**
 * Analysis status, with a spinner while the worker still has it.
 *
 * The spinner is the honest part: PENDING and IN_PROGRESS mean a background thread
 * owns this review, and a static grey pill makes a queued analysis look stuck.
 */
export function AnalysisStatusBadge({ status, className }: { status: AnalysisStatus; className?: string }) {
  const running = status === 'PENDING' || status === 'IN_PROGRESS';
  return (
    <Badge tone={ANALYSIS_STATUS_TONE[status]} dot={!running} className={className}>
      {running ? (
        <span
          className="size-2.5 animate-spin rounded-full border-2 border-current/30 border-t-current"
          aria-hidden="true"
        />
      ) : null}
      {humanizeEnum(status)}
    </Badge>
  );
}

export function VerdictBadge({ verdict, className }: { verdict: AiVerdict; className?: string }) {
  return (
    <Badge tone={VERDICT_TONE[verdict]} dot className={className}>
      {VERDICT_LABEL[verdict]}
    </Badge>
  );
}

export function RoleBadge({ role, className }: { role: Role; className?: string }) {
  return (
    <Badge tone={ROLE_TONE[role]} className={className}>
      {humanizeEnum(role)}
    </Badge>
  );
}

export function MemberRoleBadge({ role, className }: { role: MemberRole; className?: string }) {
  return (
    <Badge tone={MEMBER_ROLE_TONE[role]} className={className}>
      {humanizeEnum(role)}
    </Badge>
  );
}

export function WebhookStatusBadge({ status, className }: { status: WebhookEventStatus; className?: string }) {
  return (
    <Badge tone={WEBHOOK_STATUS_TONE[status]} dot className={className}>
      {humanizeEnum(status)}
    </Badge>
  );
}

export function VisibilityBadge({ visibility, className }: { visibility: RepositoryVisibility; className?: string }) {
  return (
    <Badge tone={VISIBILITY_TONE[visibility]} className={className}>
      {humanizeEnum(visibility)}
    </Badge>
  );
}

/**
 * The single letter GitHub puts beside a changed file. `title` carries the word,
 * because A/M/D/R is only obvious once somebody has told you.
 */
export function ChangeTypeBadge({ type, className }: { type: FileChangeType; className?: string }) {
  const tone = FILE_CHANGE_TONE[type];
  return (
    <span
      title={humanizeEnum(type)}
      className={cn(
        'inline-flex size-5 shrink-0 items-center justify-center rounded border font-mono text-[11px] font-semibold',
        tone.pill,
        className,
      )}
    >
      {FILE_CHANGE_LETTER[type]}
    </span>
  );
}
