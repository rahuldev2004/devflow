/**
 * Display formatting. No React, no API types - just values in, strings out.
 *
 * Every function takes `undefined` and answers with a placeholder rather than
 * throwing or printing "NaN". The reason is structural: the backend omits null
 * fields entirely (`non_null` inclusion), so half the fields on a freshly created
 * repository are genuinely absent, and pushing that check into every call site is
 * how "Invalid Date" ends up on a dashboard.
 */

/** What an absent value looks like. An em dash, not "N/A" - it reads as quieter. */
const DASH = '—';

const numberFormat = new Intl.NumberFormat();
const compactFormat = new Intl.NumberFormat(undefined, { notation: 'compact', maximumFractionDigits: 1 });
const dateFormat = new Intl.DateTimeFormat(undefined, { year: 'numeric', month: 'short', day: 'numeric' });
const dateTimeFormat = new Intl.DateTimeFormat(undefined, {
  year: 'numeric',
  month: 'short',
  day: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
});
const timeFormat = new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' });
const relativeFormat = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });

/**
 * The same date format, read in UTC.
 *
 * For a bare `2026-08-22` this is the only correct one. `Date` parses it as UTC
 * midnight, and formatting that in a local zone behind Greenwich prints the 21st - so
 * every metrics row, rollup and heat-strip cell would be one day early for a reader in
 * New York, consistently and invisibly.
 */
const dateFormatUtc = new Intl.DateTimeFormat(undefined, {
  year: 'numeric',
  month: 'short',
  day: 'numeric',
  timeZone: 'UTC',
});
const shortDateUtc = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', timeZone: 'UTC' });
const shortDateLocal = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' });

/** True for a date with no time in it - `LocalDate` on the wire, `Instant` never. */
const isDateOnly = (iso?: string | null): boolean => !!iso && /^\d{4}-\d{2}-\d{2}$/.test(iso);

/**
 * Parses a backend timestamp.
 *
 * Returns null rather than an `Invalid Date`, so callers cannot accidentally
 * format one. Both shapes the API produces are accepted: `Instant` serialises with
 * an offset, `LocalDate` as a bare `2026-08-22` - which `Date` reads as UTC
 * midnight, and that is the right reading for a date the backend computed in its
 * own zone.
 */
function parse(iso?: string | null): Date | null {
  if (!iso) {
    return null;
  }
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? null : date;
}

/* --- Dates --------------------------------------------------------------- */

export function formatDate(iso?: string | null): string {
  const date = parse(iso);
  if (!date) {
    return DASH;
  }
  return isDateOnly(iso) ? dateFormatUtc.format(date) : dateFormat.format(date);
}

export function formatDateTime(iso?: string | null): string {
  const date = parse(iso);
  if (!date) {
    return DASH;
  }
  // A `LocalDate` reaching this function has no time to show, and printing the midnight
  // it was parsed as would invent one - "Aug 21, 7:00 PM" for the 22nd.
  return isDateOnly(iso) ? dateFormatUtc.format(date) : dateTimeFormat.format(date);
}

export function formatTime(iso?: string | null): string {
  const date = parse(iso);
  return date ? timeFormat.format(date) : DASH;
}

/**
 * "3 hours ago", "in 2 days", "yesterday".
 *
 * Under a minute collapses to "just now": second-level precision on a timestamp
 * that is not re-rendered every second is a number that is already wrong.
 */
export function formatRelative(iso?: string | null): string {
  const date = parse(iso);
  if (!date) {
    return DASH;
  }

  const seconds = Math.round((date.getTime() - Date.now()) / 1000);
  const magnitude = Math.abs(seconds);

  if (magnitude < 45) return 'just now';
  if (magnitude < 3600) return relativeFormat.format(Math.round(seconds / 60), 'minute');
  if (magnitude < 86_400) return relativeFormat.format(Math.round(seconds / 3600), 'hour');
  if (magnitude < 2_592_000) return relativeFormat.format(Math.round(seconds / 86_400), 'day');
  if (magnitude < 31_536_000) return relativeFormat.format(Math.round(seconds / 2_592_000), 'month');
  return relativeFormat.format(Math.round(seconds / 31_536_000), 'year');
}

/** For a `title` attribute beside a relative time: the exact moment. */
export function formatExact(iso?: string | null): string {
  const date = parse(iso);
  return date ? date.toLocaleString() : DASH;
}

/**
 * "18 Aug", for a chart axis where the year is implied by the range.
 *
 * Same UTC reading as `formatDate`, for the same reason: a bare `2026-08-18` on a
 * fourteen-day axis would otherwise be labelled the 17th for half the world.
 */
export function formatShortDate(iso?: string | null): string {
  const date = parse(iso);
  if (!date) {
    return DASH;
  }
  return isDateOnly(iso) ? shortDateUtc.format(date) : shortDateLocal.format(date);
}

/**
 * "12 — 18 Aug", for a metrics window. Drops the repeated month.
 *
 * Both ends are read in the same zone they are formatted in. Reading UTC parts and then
 * printing with a local formatter is how a range comes out as "18 — 18 Aug": the parts
 * that decide whether the month repeats disagree with the parts on the screen.
 */
export function formatDateRange(fromIso?: string | null, toIso?: string | null): string {
  const from = parse(fromIso);
  const to = parse(toIso);
  if (!from || !to) {
    return DASH;
  }

  // A metrics window is two `LocalDate`s; a range over instants is possible and gets the
  // local reading, because that is the zone its own timestamps are shown in elsewhere.
  const utc = isDateOnly(fromIso) && isDateOnly(toIso);
  const short = utc ? shortDateUtc : shortDateLocal;
  const month = (date: Date) => (utc ? date.getUTCMonth() : date.getMonth());
  const year = (date: Date) => (utc ? date.getUTCFullYear() : date.getFullYear());
  const day = (date: Date) => (utc ? date.getUTCDate() : date.getDate());

  return month(from) === month(to) && year(from) === year(to)
    ? `${day(from)} ${DASH} ${short.format(to)}`
    : `${short.format(from)} ${DASH} ${short.format(to)}`;
}

/* --- Numbers ------------------------------------------------------------- */

export function formatNumber(value?: number | null): string {
  return value == null ? DASH : numberFormat.format(value);
}

/** "1.2K", "3.4M" - for tiles where the exact figure is not the point. */
export function formatCompactNumber(value?: number | null): string {
  return value == null ? DASH : compactFormat.format(value);
}

export function formatScore(value?: number | null): string {
  return value == null ? DASH : String(Math.round(value));
}

/** A 0-1 confidence as a percentage. Values above 1 are assumed to be percent already. */
export function formatConfidence(value?: number | null): string {
  if (value == null) {
    return DASH;
  }
  const percent = value <= 1 ? value * 100 : value;
  return `${Math.round(percent)}%`;
}

/** Signed line counts, as GitHub shows them. */
export function formatDiffStat(additions?: number | null, deletions?: number | null): string {
  return `+${additions ?? 0} / -${deletions ?? 0}`;
}

/* --- Durations ----------------------------------------------------------- */

/** Milliseconds as "840ms", "3.2s", "2m 14s". Analysis runs land in all three. */
export function formatDuration(ms?: number | null): string {
  if (ms == null || ms < 0) {
    return DASH;
  }
  if (ms < 1000) return `${Math.round(ms)}ms`;
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)}s`;

  const minutes = Math.floor(ms / 60_000);
  const seconds = Math.round((ms % 60_000) / 1000);
  if (minutes < 60) return seconds ? `${minutes}m ${seconds}s` : `${minutes}m`;

  const hours = Math.floor(minutes / 60);
  return `${hours}h ${minutes % 60}m`;
}

/** Fractional hours as "45m", "6.5h", "2d 3h" - merge times are all three. */
export function formatHours(hours?: number | null): string {
  if (hours == null || hours < 0) {
    return DASH;
  }
  if (hours < 1) return `${Math.round(hours * 60)}m`;
  if (hours < 48) return `${hours.toFixed(1)}h`;

  const days = Math.floor(hours / 24);
  const rest = Math.round(hours % 24);
  return rest ? `${days}d ${rest}h` : `${days}d`;
}

/** Minutes of remediation effort as "35m" or "4h 20m". */
export function formatEffort(minutes?: number | null): string {
  if (minutes == null || minutes <= 0) {
    return DASH;
  }
  if (minutes < 60) return `${Math.round(minutes)}m`;

  const hours = Math.floor(minutes / 60);
  const rest = Math.round(minutes % 60);
  return rest ? `${hours}h ${rest}m` : `${hours}h`;
}

/* --- Text ---------------------------------------------------------------- */

/**
 * Up to two letters for an avatar.
 *
 * Deliberately not "the first letter of the first two words": `Rahul Yadav` gives
 * RY, but `rahul` gives RA rather than a lonely R, and an email address falls back
 * to its local part rather than showing an @.
 */
export function initials(name?: string | null): string {
  const source = (name ?? '').split('@')[0]?.trim() ?? '';
  if (!source) {
    return '?';
  }

  const words = source.split(/[\s._-]+/).filter(Boolean);
  if (words.length >= 2) {
    return (words[0]![0]! + words[1]![0]!).toUpperCase();
  }
  return source.slice(0, 2).toUpperCase();
}

/** `src/main/java/.../AuthService.java` - keeps both ends of a long path. */
export function truncateMiddle(text: string, max = 48): string {
  if (text.length <= max) {
    return text;
  }
  const keep = Math.floor((max - 3) / 2);
  return `${text.slice(0, keep)}...${text.slice(-keep)}`;
}

/** The last segment of a path. */
export function fileName(path?: string | null): string {
  if (!path) return DASH;
  const parts = path.split('/');
  return parts[parts.length - 1] || path;
}

/** Everything but the last segment, without a trailing slash. */
export function directoryName(path?: string | null): string {
  if (!path) return '';
  const index = path.lastIndexOf('/');
  return index <= 0 ? '' : path.slice(0, index);
}

/** `owner/name` split, for showing the owner quieter than the repository. */
export function splitFullName(fullName: string): { owner: string; name: string } {
  const index = fullName.indexOf('/');
  return index < 0
    ? { owner: '', name: fullName }
    : { owner: fullName.slice(0, index), name: fullName.slice(index + 1) };
}

export function pluralize(count: number, singular: string, plural?: string): string {
  return count === 1 ? singular : (plural ?? `${singular}s`);
}

/** "3 findings", "1 finding". */
export function countOf(count: number, singular: string, plural?: string): string {
  return `${numberFormat.format(count)} ${pluralize(count, singular, plural)}`;
}

/**
 * A SCREAMING_SNAKE enum constant as a label: `REQUEST_CHANGES` to
 * `Request changes`. Sentence case, not Title Case - it reads as prose in a
 * sentence and as a label in a badge, where Title Case only manages the second.
 */
export function humanizeEnum(value?: string | null): string {
  if (!value) {
    return DASH;
  }
  const words = value.toLowerCase().replace(/_/g, ' ');
  return words.charAt(0).toUpperCase() + words.slice(1);
}

export { DASH };
