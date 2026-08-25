import { useState } from 'react';

import { cn } from '../../lib/cn';
import { initials } from '../../lib/format';

/**
 * A user's avatar, or their initials.
 *
 * The fallback is not a placeholder silhouette. Most users here signed up with an
 * email and have no GitHub avatar at all, so the "fallback" is the normal case, and a
 * page of identical grey heads tells the reader nothing about who reviewed what.
 *
 * Colour is derived from the name, so the same person is the same colour on every
 * screen without storing anything.
 */

/**
 * The tint carries the identity; the letters stay in the text colour.
 *
 * Initials in the series colour itself measured 3.3-4.7:1 on their own tint, which
 * is below the 4.5:1 a 10px capital needs. `text-ink` on the same tints measures
 * 11.8:1 or better across all six, and the circle is still six distinguishable
 * colours - the thing the colour was there to do.
 */
const PALETTE = [
  'bg-chart-1/20',
  'bg-chart-2/20',
  'bg-chart-3/20',
  'bg-chart-4/20',
  'bg-chart-5/20',
  'bg-chart-6/20',
];

const SIZES = {
  xs: 'size-6 text-[10px]',
  sm: 'size-8 text-xs',
  md: 'size-10 text-sm',
  lg: 'size-14 text-base',
} as const;

export type AvatarSize = keyof typeof SIZES;

/**
 * A stable index from a string.
 *
 * djb2, because the obvious alternative - summing char codes - gives the same number
 * for "Ana" and "Naa", and a team page is exactly where two people with rearranged
 * initials sit next to each other.
 */
function paletteIndex(seed: string): number {
  let hash = 5381;
  for (let index = 0; index < seed.length; index += 1) {
    hash = ((hash << 5) + hash + seed.charCodeAt(index)) | 0;
  }
  return Math.abs(hash) % PALETTE.length;
}

export function Avatar({
  name,
  src,
  size = 'md',
  className,
  title,
}: {
  name?: string | null;
  src?: string | null;
  size?: AvatarSize;
  className?: string;
  title?: string;
}) {
  // A URL that 404s leaves a broken-image icon, which looks worse than initials.
  const [broken, setBroken] = useState(false);
  const label = name ?? '';
  const shared = cn('shrink-0 rounded-full object-cover', SIZES[size], className);

  if (src && !broken) {
    return (
      <img
        src={src}
        alt={label ? `${label}'s avatar` : 'Avatar'}
        title={title ?? label}
        loading="lazy"
        onError={() => setBroken(true)}
        className={cn(shared, 'border border-line')}
      />
    );
  }

  return (
    <span
      title={title ?? label}
      aria-hidden={label ? undefined : true}
      className={cn(
        shared,
        'inline-flex items-center justify-center font-semibold text-ink select-none',
        PALETTE[paletteIndex(label || '?')],
      )}
    >
      {initials(label)}
    </span>
  );
}

/**
 * Overlapping avatars for "and four others".
 *
 * The count is of the whole set, not the remainder, so the caller passes the full
 * list and this decides how many fit.
 */
export function AvatarStack({
  people,
  max = 4,
  size = 'sm',
  className,
}: {
  people: { name?: string | null; avatarUrl?: string | null }[];
  max?: number;
  size?: AvatarSize;
  className?: string;
}) {
  const shown = people.slice(0, max);
  const extra = people.length - shown.length;

  return (
    <div className={cn('flex items-center', className)}>
      {shown.map((person, index) => (
        <Avatar
          key={`${person.name ?? 'unknown'}-${index}`}
          name={person.name}
          src={person.avatarUrl}
          size={size}
          className={cn('ring-2 ring-surface', index > 0 && '-ml-2')}
        />
      ))}
      {extra > 0 ? (
        <span
          className={cn(
            '-ml-2 inline-flex items-center justify-center rounded-full bg-raised font-semibold text-ink-2 ring-2 ring-surface',
            SIZES[size],
          )}
        >
          +{extra}
        </span>
      ) : null}
    </div>
  );
}
