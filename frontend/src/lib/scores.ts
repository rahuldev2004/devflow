import { humanizeEnum } from './format';
import type {
  AiVerdict,
  AnalysisStatus,
  CodeReviewResponse,
  CountByLabelResponse,
  FileChangeType,
  FindingCategory,
  FindingStatus,
  Language,
  MemberRole,
  PullRequestState,
  RepositoryVisibility,
  ReviewTrigger,
  Role,
  Severity,
  WebhookEventStatus,
} from '../types/api';

/**
 * Where a value becomes a colour.
 *
 * Every badge, ring, bar and legend in the app reads its colours from this file.
 * The alternative - a `severity === 'CRITICAL' ? 'text-red-500' : ...` beside each
 * one - is how a CRITICAL finding ends up rose on the dashboard and red on the
 * security page, and how a severity legend stops matching the chart it labels.
 *
 * One rule matters here and is easy to break:
 *
 *   **Every class name is written out in full.**
 *
 * Tailwind generates utilities by scanning source text for literal class strings.
 * `` `bg-sev-${severity.toLowerCase()}` `` produces the right string at runtime and
 * no CSS at all, so the badge renders transparent. It is verbose on purpose.
 */

/** The class sets a badge, bar or ring needs, for one semantic value. */
export interface Tone {
  /** Foreground only, for text and icons on the page background. */
  text: string;
  /** A tinted pill: background, text and border together. */
  pill: string;
  /** A solid fill, for meter bars and legend swatches. */
  fill: string;
  /**
   * The raw colour, for SVG `fill`/`stroke` attributes and gradient stops, where a
   * class cannot reach. Same token the utilities above resolve to.
   */
  css: string;
}

const tone = (text: string, pill: string, fill: string, css: string): Tone => ({ text, pill, fill, css });

/* --- Severity ------------------------------------------------------------ */

/**
 * Deliberately its own palette, not the verdict palette below. A MEDIUM finding and
 * a mediocre score are different statements; sharing amber between them makes the
 * legend lie about which one the reader is looking at.
 */
export const SEVERITY_TONE: Record<Severity, Tone> = {
  CRITICAL: tone(
    'text-sev-critical',
    'bg-sev-critical/10 text-sev-critical border-sev-critical/30',
    'bg-sev-critical',
    'var(--color-sev-critical)',
  ),
  HIGH: tone(
    'text-sev-high',
    'bg-sev-high/10 text-sev-high border-sev-high/30',
    'bg-sev-high',
    'var(--color-sev-high)',
  ),
  MEDIUM: tone(
    'text-sev-medium',
    'bg-sev-medium/10 text-sev-medium border-sev-medium/30',
    'bg-sev-medium',
    'var(--color-sev-medium)',
  ),
  LOW: tone('text-sev-low', 'bg-sev-low/10 text-sev-low border-sev-low/30', 'bg-sev-low', 'var(--color-sev-low)'),
  INFO: tone(
    'text-sev-info',
    'bg-sev-info/10 text-sev-info border-sev-info/30',
    'bg-sev-info',
    'var(--color-sev-info)',
  ),
};

const SEVERITY_RANK: Record<Severity, number> = { CRITICAL: 0, HIGH: 1, MEDIUM: 2, LOW: 3, INFO: 4 };

/** Worst first, matching the backend's ordering so a client sort never fights it. */
export function compareSeverity(a: Severity, b: Severity): number {
  return SEVERITY_RANK[a] - SEVERITY_RANK[b];
}

/** True for the two severities that block a merge in the blueprint's rules. */
export function isBlocking(severity: Severity): boolean {
  return severity === 'CRITICAL' || severity === 'HIGH';
}

/* --- Scores -------------------------------------------------------------- */

export type ScoreBand = 'excellent' | 'good' | 'fair' | 'poor' | 'critical';

export interface ScoreVerdict {
  band: ScoreBand;
  /** One word, for under a ring. */
  label: string;
  tone: Tone;
}

const EXCELLENT = tone('text-good', 'bg-good/10 text-good border-good/30', 'bg-good', 'var(--color-good)');
const ACCEPTABLE = tone('text-info', 'bg-info/10 text-info border-info/30', 'bg-info', 'var(--color-info)');
const MEDIOCRE = tone('text-warn', 'bg-warn/10 text-warn border-warn/30', 'bg-warn', 'var(--color-warn)');
const POOR = tone('text-bad', 'bg-bad/10 text-bad border-bad/30', 'bg-bad', 'var(--color-bad)');
const UNKNOWN = tone('text-ink-3', 'bg-ink-3/10 text-ink-3 border-line-strong', 'bg-ink-3', 'var(--color-ink-3)');

/**
 * A 0-100 score as a verdict.
 *
 * Four thresholds, and they are the same ones the backend's grading uses - a page
 * calling 72 "Good" while the API calls the same number "Fair" is a bug the user
 * cannot report, because both numbers are right.
 *
 * An absent score is not zero. A pull request queued a second ago has no scores at
 * all, and rendering that as a red 0 accuses the author of something they have not
 * done yet.
 */
export function scoreVerdict(score?: number | null): ScoreVerdict {
  if (score == null) {
    return { band: 'fair', label: 'Not scored', tone: UNKNOWN };
  }
  if (score >= 90) return { band: 'excellent', label: 'Excellent', tone: EXCELLENT };
  if (score >= 75) return { band: 'good', label: 'Good', tone: ACCEPTABLE };
  if (score >= 60) return { band: 'fair', label: 'Fair', tone: MEDIOCRE };
  if (score >= 40) return { band: 'poor', label: 'Poor', tone: POOR };
  return { band: 'critical', label: 'Critical', tone: POOR };
}

export function scoreTone(score?: number | null): Tone {
  return scoreVerdict(score).tone;
}

/** The five score dimensions, in the order every screen shows them. */
export interface ScoreDimension {
  key: 'overallScore' | 'qualityScore' | 'securityScore' | 'performanceScore' | 'maintainabilityScore';
  label: string;
  /** What the number means, for a tooltip - the labels alone are ambiguous. */
  hint: string;
}

export const SCORE_DIMENSIONS: readonly ScoreDimension[] = [
  { key: 'overallScore', label: 'Overall', hint: 'Weighted average of the four dimensions below' },
  { key: 'qualityScore', label: 'Quality', hint: 'Method length, nesting, duplication, naming, dead code' },
  { key: 'securityScore', label: 'Security', hint: 'Secrets, injection, weak crypto, transport and CORS' },
  { key: 'performanceScore', label: 'Performance', hint: 'Queries in loops, unbounded reads, quadratic work' },
  {
    key: 'maintainabilityScore',
    label: 'Maintainability',
    hint: 'Cyclomatic complexity, file and method size, coupling',
  },
];

/** The four dimensions without the overall, for a chart that would otherwise double-count it. */
export const DETAIL_DIMENSIONS: readonly ScoreDimension[] = SCORE_DIMENSIONS.slice(1);

export interface DimensionValue extends ScoreDimension {
  value?: number;
}

/** Pulls the five scores off a review in display order, absences included. */
export function dimensionValues(
  review: Pick<CodeReviewResponse, ScoreDimension['key']> | undefined,
  dimensions: readonly ScoreDimension[] = SCORE_DIMENSIONS,
): DimensionValue[] {
  return dimensions.map((dimension) => ({ ...dimension, value: review?.[dimension.key] }));
}

/**
 * The per-severity counts off a review, as a list.
 *
 * The DTO has them as five separate primitive fields, which is right for the wire and
 * wrong for rendering - it forces every chart and tile row to spell the same five
 * lines out again.
 */
export function severityCounts(
  review: Pick<CodeReviewResponse, 'criticalCount' | 'highCount' | 'mediumCount' | 'lowCount' | 'infoCount'>,
): { severity: Severity; count: number }[] {
  return [
    { severity: 'CRITICAL', count: review.criticalCount },
    { severity: 'HIGH', count: review.highCount },
    { severity: 'MEDIUM', count: review.mediumCount },
    { severity: 'LOW', count: review.lowCount },
    { severity: 'INFO', count: review.infoCount },
  ];
}

/**
 * One label's count out of a `CountByLabelResponse[]`, zero when absent.
 *
 * The analytics endpoints return only the labels they have rows for, so "missing" and
 * "zero" are the same answer - and every caller that renders a fixed set of labels
 * (the five severities, the three pull request states) needs that collapse.
 */
export function countFor(rows: readonly CountByLabelResponse[], label: string): number {
  return rows.find((row) => row.label === label)?.count ?? 0;
}

/* --- Outcomes ------------------------------------------------------------ */

/**
 * Three tones for a plain boolean, where the boolean is an outcome.
 *
 * Aliases of the bands above rather than new colours, so "it worked" is the same green
 * as an excellent score and "it was refused" the same red as a poor one.
 *
 * Their scope is narrow on purpose: an audit entry that succeeded or was refused, a
 * webhook signature that verified or did not, an integration that is live or mocked.
 * They are **not** for a severity, a score band or a status enum - those have their own
 * maps in this file, and reaching for `FAILURE_TONE` because a finding is CRITICAL is
 * how a page ends up with two different reds meaning two different things.
 */
export const SUCCESS_TONE: Tone = EXCELLENT;
export const FAILURE_TONE: Tone = POOR;

/**
 * A deliberate choice rather than a fault.
 *
 * Distinct from the two above because "mocked" is not a failure - a deployment running
 * with no credentials is configured correctly - and painting the intended default red
 * teaches the reader to ignore red.
 */
export const NEUTRAL_TONE: Tone = ACCEPTABLE;

/* --- Statuses and states ------------------------------------------------- */

export const FINDING_STATUS_TONE: Record<FindingStatus, Tone> = {
  OPEN: MEDIOCRE,
  ACKNOWLEDGED: ACCEPTABLE,
  RESOLVED: EXCELLENT,
  FALSE_POSITIVE: UNKNOWN,
  IGNORED: UNKNOWN,
};

/** Whether a finding still counts against the repository. */
export function isOpen(status: FindingStatus): boolean {
  return status === 'OPEN' || status === 'ACKNOWLEDGED';
}

export const ANALYSIS_STATUS_TONE: Record<AnalysisStatus, Tone> = {
  PENDING: UNKNOWN,
  IN_PROGRESS: ACCEPTABLE,
  COMPLETED: EXCELLENT,
  FAILED: POOR,
  SKIPPED: UNKNOWN,
};

/**
 * Whether a review is still moving, and therefore whether the page should keep
 * asking. Analysis is queued to a worker thread, so a freshly triggered review
 * answers PENDING and the only honest thing a page can do is poll.
 */
export function isRunning(status: AnalysisStatus): boolean {
  return status === 'PENDING' || status === 'IN_PROGRESS';
}

export const PR_STATE_TONE: Record<PullRequestState, Tone> = {
  OPEN: EXCELLENT,
  DRAFT: UNKNOWN,
  MERGED: tone('text-brand-bright', 'bg-brand/10 text-brand-bright border-brand/30', 'bg-brand', 'var(--color-brand)'),
  CLOSED: POOR,
};

export const VERDICT_TONE: Record<AiVerdict, Tone> = {
  APPROVE: EXCELLENT,
  COMMENT: ACCEPTABLE,
  REQUEST_CHANGES: MEDIOCRE,
};

/** The reviewer's verdict as a sentence, since "COMMENT" alone says very little. */
export const VERDICT_LABEL: Record<AiVerdict, string> = {
  APPROVE: 'Approve',
  COMMENT: 'Comment',
  REQUEST_CHANGES: 'Request changes',
};

/**
 * The four finding categories, on the first four series slots in the enum's own order.
 *
 * In order and without gaps, deliberately. The series palette guarantees that
 * *neighbouring* slots stay apart - for a colour-blind reader as well as everyone
 * else - so a set that used slots 1, 3 and 5 would be a set nobody had checked.
 */
export const CATEGORY_TONE: Record<FindingCategory, Tone> = {
  QUALITY: tone(
    'text-chart-1',
    'bg-chart-1/10 text-chart-1 border-chart-1/30',
    'bg-chart-1',
    'var(--color-chart-1)',
  ),
  SECURITY: tone(
    'text-chart-2',
    'bg-chart-2/10 text-chart-2 border-chart-2/30',
    'bg-chart-2',
    'var(--color-chart-2)',
  ),
  PERFORMANCE: tone(
    'text-chart-3',
    'bg-chart-3/10 text-chart-3 border-chart-3/30',
    'bg-chart-3',
    'var(--color-chart-3)',
  ),
  MAINTAINABILITY: tone(
    'text-chart-4',
    'bg-chart-4/10 text-chart-4 border-chart-4/30',
    'bg-chart-4',
    'var(--color-chart-4)',
  ),
};

export const ROLE_TONE: Record<Role, Tone> = {
  ADMIN: tone('text-brand-bright', 'bg-brand/10 text-brand-bright border-brand/30', 'bg-brand', 'var(--color-brand)'),
  DEVELOPER: ACCEPTABLE,
  VIEWER: UNKNOWN,
};

export const MEMBER_ROLE_TONE: Record<MemberRole, Tone> = {
  OWNER: tone('text-brand-bright', 'bg-brand/10 text-brand-bright border-brand/30', 'bg-brand', 'var(--color-brand)'),
  MAINTAINER: ACCEPTABLE,
  CONTRIBUTOR: EXCELLENT,
  VIEWER: UNKNOWN,
};

export const WEBHOOK_STATUS_TONE: Record<WebhookEventStatus, Tone> = {
  RECEIVED: UNKNOWN,
  PROCESSING: ACCEPTABLE,
  PROCESSED: EXCELLENT,
  FAILED: POOR,
  IGNORED: UNKNOWN,
  /**
   * Rejected is not Failed. A rejected delivery had a bad signature - somebody sent
   * us something we could not verify - and that deserves the same colour as a
   * critical finding, not the grey of "not interesting".
   */
  REJECTED: POOR,
};

export const FILE_CHANGE_TONE: Record<FileChangeType, Tone> = {
  ADDED: EXCELLENT,
  MODIFIED: MEDIOCRE,
  REMOVED: POOR,
  RENAMED: ACCEPTABLE,
  COPIED: ACCEPTABLE,
  CHANGED: MEDIOCRE,
  UNCHANGED: UNKNOWN,
};

/** Single letters for a dense file list, where a word per row would not fit. */
export const FILE_CHANGE_LETTER: Record<FileChangeType, string> = {
  ADDED: 'A',
  MODIFIED: 'M',
  REMOVED: 'D',
  RENAMED: 'R',
  COPIED: 'C',
  CHANGED: 'M',
  UNCHANGED: 'U',
};

export const VISIBILITY_TONE: Record<RepositoryVisibility, Tone> = {
  PUBLIC: ACCEPTABLE,
  PRIVATE: UNKNOWN,
  INTERNAL: MEDIOCRE,
};

export const TRIGGER_LABEL: Record<ReviewTrigger, string> = {
  WEBHOOK: 'Webhook',
  MANUAL: 'Manual',
  SCHEDULED: 'Scheduled',
  DEMO: 'Demo',
};

/* --- Languages ----------------------------------------------------------- */

/**
 * Names as their communities write them. `humanizeEnum` would give "Javascript",
 * "Typescript" and "Csharp", which reads as though nobody involved had used them.
 */
const LANGUAGE_LABEL: Partial<Record<Language, string>> = {
  JAVASCRIPT: 'JavaScript',
  TYPESCRIPT: 'TypeScript',
  CSHARP: 'C#',
  CPP: 'C++',
  C: 'C',
  PHP: 'PHP',
  SQL: 'SQL',
  HTML: 'HTML',
  CSS: 'CSS',
  YAML: 'YAML',
  JSON: 'JSON',
  XML: 'XML',
  GO: 'Go',
};

export function languageLabel(language?: Language | null): string {
  if (!language) {
    return humanizeEnum(language);
  }
  return LANGUAGE_LABEL[language] ?? humanizeEnum(language);
}

/* --- Charts -------------------------------------------------------------- */

/**
 * The categorical series palette, in assignment order.
 *
 * Six, because a legend past six entries stops being readable and the answer is to
 * group the tail into "Other" rather than to add a seventh colour nobody can name.
 *
 * Assign from the front and never skip: the palette is validated on *neighbouring*
 * pairs, so slots 1-2-3 are checked against each other and slots 1-3-5 are not.
 */
export const CHART_COLORS: readonly string[] = [
  'var(--color-chart-1)',
  'var(--color-chart-2)',
  'var(--color-chart-3)',
  'var(--color-chart-4)',
  'var(--color-chart-5)',
  'var(--color-chart-6)',
];

export function chartColor(index: number): string {
  return CHART_COLORS[index % CHART_COLORS.length]!;
}

/**
 * How many series a form may carry.
 *
 * A bar, line, stack or donut only ever puts *neighbours* next to each other, so it
 * can use all six. A radar overlay - or anything where two arbitrary marks can end
 * up touching - is held to three, which is where the all-pairs separation stops
 * holding. Past the cap the answer is fewer series, not more colours.
 */
export const SERIES_CAP = { adjacent: 6, overlapping: 3 } as const;

/** The five-step magnitude ramp, dark to light. Index 0 is the smallest non-zero value. */
export const HEAT_COLORS: readonly string[] = [
  'var(--color-heat-1)',
  'var(--color-heat-2)',
  'var(--color-heat-3)',
  'var(--color-heat-4)',
  'var(--color-heat-5)',
];

/**
 * A value's step on the heat ramp, or `null` for nothing at all.
 *
 * Zero is not the bottom of the ramp, it is off the ramp: a day with no activity and
 * a day with one commit are different facts, and giving them the same colour is how a
 * heat strip stops showing when work actually happened.
 */
export function heatColor(value: number, max: number): string | null {
  if (!Number.isFinite(value) || value <= 0) return null;
  if (!Number.isFinite(max) || max <= 0) return HEAT_COLORS[0]!;
  const step = Math.ceil((Math.min(value, max) / max) * HEAT_COLORS.length);
  return HEAT_COLORS[Math.min(step, HEAT_COLORS.length) - 1]!;
}
