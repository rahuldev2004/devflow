import { cn } from '../../lib/cn';
import { formatScore } from '../../lib/format';
import { DETAIL_DIMENSIONS, SCORE_DIMENSIONS, dimensionValues, scoreVerdict } from '../../lib/scores';
import type { ScoreDimension } from '../../lib/scores';
import type { CodeReviewResponse } from '../../types/api';

/**
 * Score displays: a ring, a bar, and the grid of five that a review header shows.
 *
 * SVG rather than a conic-gradient. A gradient ring cannot be given a round cap on
 * its leading edge, animates by repainting the whole element, and needs a second
 * element punched out of the middle - `stroke-dasharray` on a circle is one element
 * and one interpolated number.
 */

/**
 * The circular score.
 *
 * `size` is in pixels and set explicitly rather than inherited, because this renders
 * at 112px in a review header and at 36px in a table row, and a ring that scales with
 * its container ends up with a two-pixel stroke in one place and a twelve-pixel one in
 * the other.
 */
export function ScoreRing({
  score,
  size = 96,
  label,
  className,
}: {
  score?: number | null;
  size?: number;
  /** Under the number - the dimension name, not the verdict. */
  label?: string;
  className?: string;
}) {
  const verdict = scoreVerdict(score);
  const stroke = Math.max(3, Math.round(size / 14));
  const radius = (size - stroke) / 2;
  const circumference = 2 * Math.PI * radius;

  // An absent score draws no arc at all. Drawing zero would be a full red ring, which
  // says "this failed" about a review that has not run.
  const fraction = score == null ? 0 : Math.min(Math.max(score, 0), 100) / 100;

  return (
    <div className={cn('inline-flex flex-col items-center gap-1.5', className)}>
      <div className="relative" style={{ width: size, height: size }}>
        <svg
          width={size}
          height={size}
          viewBox={`0 0 ${size} ${size}`}
          // Zero degrees on an SVG circle is at three o'clock; a score ring has to
          // start at twelve.
          className="-rotate-90"
          aria-hidden="true"
        >
          <circle
            cx={size / 2}
            cy={size / 2}
            r={radius}
            fill="none"
            stroke="var(--color-line)"
            strokeWidth={stroke}
          />
          {fraction > 0 ? (
            <circle
              cx={size / 2}
              cy={size / 2}
              r={radius}
              fill="none"
              stroke={verdict.tone.css}
              strokeWidth={stroke}
              strokeLinecap="round"
              strokeDasharray={circumference}
              strokeDashoffset={circumference * (1 - fraction)}
              className="transition-[stroke-dashoffset] duration-700 ease-out"
            />
          ) : null}
        </svg>

        <div className="absolute inset-0 flex flex-col items-center justify-center">
          <span
            className={cn('leading-none font-semibold tabular-nums', verdict.tone.text)}
            style={{ fontSize: Math.round(size / 3.2) }}
          >
            {formatScore(score)}
          </span>
        </div>
      </div>

      {label ? <span className="text-xs text-ink-2">{label}</span> : null}
    </div>
  );
}

/** The horizontal form, for a list of dimensions where five rings would not fit. */
export function ScoreBar({
  score,
  label,
  hint,
  className,
}: {
  score?: number | null;
  label: string;
  hint?: string;
  className?: string;
}) {
  const verdict = scoreVerdict(score);
  const width = score == null ? 0 : Math.min(Math.max(score, 0), 100);

  return (
    <div className={cn('space-y-1.5', className)}>
      <div className="flex items-baseline justify-between gap-2">
        <span className="truncate text-xs text-ink-2" title={hint}>
          {label}
        </span>
        <span className={cn('text-xs font-semibold tabular-nums', verdict.tone.text)}>{formatScore(score)}</span>
      </div>
      <div
        className="h-1.5 overflow-hidden rounded-full bg-line"
        role="meter"
        aria-valuenow={score ?? undefined}
        aria-valuemin={0}
        aria-valuemax={100}
        aria-label={label}
      >
        <div
          className={cn('h-full rounded-full transition-[width] duration-700 ease-out', verdict.tone.fill)}
          style={{ width: `${width}%` }}
        />
      </div>
    </div>
  );
}

/**
 * The five dimensions of a review.
 *
 * `variant="rings"` for a detail header, `"bars"` where vertical space is short. Both
 * read the same list from `scores.ts`, so a sixth dimension added to the backend
 * appears in both without touching either.
 */
export function ScoreGrid({
  review,
  variant = 'bars',
  includeOverall = true,
  className,
}: {
  review: Pick<CodeReviewResponse, ScoreDimension['key']> | undefined;
  variant?: 'rings' | 'bars';
  includeOverall?: boolean;
  className?: string;
}) {
  const values = dimensionValues(review, includeOverall ? SCORE_DIMENSIONS : DETAIL_DIMENSIONS);

  if (variant === 'rings') {
    return (
      <div className={cn('flex flex-wrap items-start justify-center gap-6', className)}>
        {values.map((dimension) => (
          <ScoreRing
            key={dimension.key}
            score={dimension.value}
            label={dimension.label}
            size={dimension.key === 'overallScore' ? 104 : 72}
          />
        ))}
      </div>
    );
  }

  return (
    <div className={cn('grid gap-4 sm:grid-cols-2', className)}>
      {values.map((dimension) => (
        <ScoreBar
          key={dimension.key}
          score={dimension.value}
          label={dimension.label}
          hint={dimension.hint}
        />
      ))}
    </div>
  );
}

/**
 * A score small enough for a table cell: the number, in its verdict colour, with a
 * short bar beneath. No ring - at 20px a ring is a coloured smudge.
 */
export function ScoreCell({ score, className }: { score?: number | null; className?: string }) {
  const verdict = scoreVerdict(score);
  const width = score == null ? 0 : Math.min(Math.max(score, 0), 100);

  return (
    <div className={cn('inline-flex min-w-14 flex-col gap-1', className)}>
      <span className={cn('text-sm font-semibold tabular-nums', verdict.tone.text)}>{formatScore(score)}</span>
      <span className="block h-1 w-full overflow-hidden rounded-full bg-line" aria-hidden="true">
        <span className={cn('block h-full rounded-full', verdict.tone.fill)} style={{ width: `${width}%` }} />
      </span>
    </div>
  );
}
