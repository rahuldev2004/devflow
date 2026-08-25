import { useMemo } from 'react';
import type { ReactNode } from 'react';

import { cn } from '../../lib/cn';

/**
 * Code display: a snippet with a gutter, and a unified diff.
 *
 * No syntax highlighting. Highlighting twenty languages needs a tokeniser per
 * language - Shiki is a megabyte, Prism is a plugin per grammar - and what a reviewer
 * needs from these panels is which line and what changed, both of which are structure
 * rather than colour. The one thing that is coloured is the finding's own line, which
 * is the thing highlighting would have hidden among six other colours.
 */

interface NumberedLine {
  number: number;
  text: string;
}

/**
 * Splits a snippet into numbered lines.
 *
 * The backend already numbers them. `SourceFile.snippet` emits `"142: query += input;"`
 * per line, precisely so that a snippet stored in the database still says where it came
 * from - and a client that re-numbered from one would relabel line 142 as line 3.
 *
 * So the prefix is parsed off and reused, and `firstLine` is only the fallback for a
 * snippet that arrived without one.
 */
function parseSnippet(code: string, firstLine: number): NumberedLine[] {
  const raw = code.replace(/\n+$/, '').split('\n');

  const parsed = raw.map((line) => /^\s*(\d+):\s?(.*)$/.exec(line));
  // All-or-nothing: a snippet where only some lines carry a prefix is a snippet whose
  // code happens to start with digits, and mixing the two numbering schemes is worse
  // than ignoring the prefixes.
  const numbered = parsed.every((match, index) => match !== null || raw[index]!.trim() === '');

  if (numbered) {
    let previous = firstLine - 1;
    return raw.map((line, index) => {
      const match = parsed[index];
      previous = match ? Number(match[1]) : previous + 1;
      return { number: previous, text: match ? (match[2] ?? '') : line };
    });
  }

  return raw.map((line, index) => ({ number: firstLine + index, text: line }));
}

export function CodeBlock({
  code,
  firstLine = 1,
  highlightFrom,
  highlightTo,
  className,
  maxHeight = '22rem',
}: {
  code: string;
  /** Used only when the snippet carries no line numbers of its own. */
  firstLine?: number;
  /** The finding's line range. Absolute file line numbers, as the API reports them. */
  highlightFrom?: number;
  highlightTo?: number;
  className?: string;
  maxHeight?: string;
}) {
  const lines = useMemo(() => parseSnippet(code, firstLine), [code, firstLine]);

  const from = highlightFrom ?? -1;
  const to = highlightTo ?? highlightFrom ?? -1;

  return (
    <div
      className={cn('overflow-auto rounded-lg border border-line bg-canvas font-mono text-xs', className)}
      style={{ maxHeight }}
    >
      {/*
        A table, so the gutter column sizes itself to the widest line number and stays
        aligned when the code scrolls sideways. A flex row with a fixed-width gutter
        misaligns the moment a file passes line 999.
      */}
      <table className="w-full border-collapse">
        <tbody>
          {lines.map((line, index) => {
            const marked = line.number >= from && line.number <= to;
            return (
              <tr key={`${line.number}-${index}`} className={marked ? 'bg-warn/10' : undefined}>
                <td
                  className={cn(
                    'w-px border-r border-line px-3 text-right align-top tabular-nums select-none',
                    marked ? 'text-warn' : 'text-ink-3',
                  )}
                >
                  {line.number}
                </td>
                <td className="px-3 py-px whitespace-pre align-top text-ink-2">
                  {line.text || ' '}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

/* --- Unified diff -------------------------------------------------------- */

type DiffKind = 'add' | 'remove' | 'context' | 'hunk' | 'meta';

interface DiffLine {
  kind: DiffKind;
  text: string;
  oldNumber?: number;
  newNumber?: number;
}

/**
 * Parses a GitHub `patch` into numbered lines.
 *
 * The line numbers come from the hunk headers - `@@ -12,7 +12,9 @@` - and are tracked
 * separately for the two sides, because that is the only way a removed line can show
 * its old number and no new one. A patch with no headers (rare, but a mock fixture can
 * produce one) still renders; its lines simply carry no numbers.
 */
function parsePatch(patch: string): DiffLine[] {
  const result: DiffLine[] = [];
  let oldLine = 0;
  let newLine = 0;

  for (const raw of patch.replace(/\n+$/, '').split('\n')) {
    const hunk = /^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@/.exec(raw);
    if (hunk) {
      oldLine = Number(hunk[1]);
      newLine = Number(hunk[2]);
      result.push({ kind: 'hunk', text: raw });
      continue;
    }

    if (raw.startsWith('+')) {
      result.push({ kind: 'add', text: raw.slice(1), newNumber: newLine });
      newLine += 1;
    } else if (raw.startsWith('-')) {
      result.push({ kind: 'remove', text: raw.slice(1), oldNumber: oldLine });
      oldLine += 1;
    } else if (raw.startsWith('\\')) {
      // "\ No newline at end of file" - real content in the patch, not a code line.
      result.push({ kind: 'meta', text: raw });
    } else {
      const text = raw.startsWith(' ') ? raw.slice(1) : raw;
      result.push({ kind: 'context', text, oldNumber: oldLine, newNumber: newLine });
      oldLine += 1;
      newLine += 1;
    }
  }

  return result;
}

const DIFF_ROW: Record<DiffKind, string> = {
  add: 'bg-good/10',
  remove: 'bg-bad/10',
  context: '',
  hunk: 'bg-raised',
  meta: '',
};

const DIFF_TEXT: Record<DiffKind, string> = {
  add: 'text-good',
  remove: 'text-bad',
  context: 'text-ink-2',
  hunk: 'text-ink-3',
  meta: 'text-ink-3 italic',
};

const DIFF_MARK: Record<DiffKind, string> = {
  add: '+',
  remove: '-',
  context: ' ',
  hunk: '',
  meta: '',
};

export function DiffView({
  patch,
  className,
  maxHeight = '32rem',
}: {
  patch: string;
  className?: string;
  maxHeight?: string;
}) {
  const lines = useMemo(() => parsePatch(patch), [patch]);

  return (
    <div
      className={cn('overflow-auto rounded-lg border border-line bg-canvas font-mono text-xs', className)}
      style={{ maxHeight }}
    >
      <table className="w-full border-collapse">
        <tbody>
          {lines.map((line, index) => (
            <tr key={index} className={DIFF_ROW[line.kind]}>
              <td className="w-px px-2 text-right align-top text-ink-3 tabular-nums select-none">
                {line.oldNumber ?? ''}
              </td>
              <td className="w-px border-r border-line px-2 text-right align-top text-ink-3 tabular-nums select-none">
                {line.newNumber ?? ''}
              </td>
              <td className={cn('px-2 py-px whitespace-pre align-top', DIFF_TEXT[line.kind])}>
                {/*
                  The +/- stays in the text rather than becoming a border, so that
                  copying a diff out of the page produces something `git apply` can read.
                */}
                <span className="select-none">{DIFF_MARK[line.kind]}</span>
                {line.text || ' '}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** A file path, a rule id, a branch name - anything monospaced inside a sentence. */
export function InlineCode({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <code className={cn('rounded bg-raised px-1.5 py-0.5 font-mono text-[0.85em] text-ink', className)}>
      {children}
    </code>
  );
}
