import { useId } from 'react';
import type { ComponentPropsWithoutRef, ReactNode } from 'react';

import { cn } from '../../lib/cn';
import { ApiError } from '../../lib/http';

/**
 * Form controls.
 *
 * `Field` owns the label, the hint and the error, and wires the ids that connect
 * them - `htmlFor`, `aria-describedby`, `aria-invalid`. Doing that by hand at each
 * call site is how a form ends up with three labels that click nothing and an error
 * a screen reader never announces.
 */

const CONTROL =
  'w-full rounded-lg border bg-canvas px-3 text-sm text-ink transition-colors placeholder:text-ink-3 disabled:cursor-not-allowed disabled:opacity-50';

const CONTROL_IDLE = 'border-line-strong hover:border-ink-3 focus:border-brand';
const CONTROL_INVALID = 'border-bad/60 hover:border-bad focus:border-bad';

function controlClasses(invalid: boolean | undefined, className: string | undefined, extra: string) {
  return cn(CONTROL, extra, invalid ? CONTROL_INVALID : CONTROL_IDLE, className);
}

export function Input({
  invalid,
  className,
  ...rest
}: ComponentPropsWithoutRef<'input'> & { invalid?: boolean }) {
  return (
    <input
      aria-invalid={invalid || undefined}
      className={controlClasses(invalid, className, 'h-9')}
      {...rest}
    />
  );
}

export function Textarea({
  invalid,
  className,
  rows = 4,
  ...rest
}: ComponentPropsWithoutRef<'textarea'> & { invalid?: boolean }) {
  return (
    <textarea
      rows={rows}
      aria-invalid={invalid || undefined}
      className={controlClasses(invalid, className, 'py-2 leading-relaxed')}
      {...rest}
    />
  );
}

/**
 * A native select, restyled.
 *
 * Native on purpose. A custom listbox has to reimplement keyboard navigation, type-
 * ahead, touch behaviour and the mobile wheel picker, and every one of those is
 * something this app would get slightly wrong for no gain - the filters here are six
 * options long, not six hundred.
 *
 * The arrow is drawn in the wrapper because `appearance-none` removes the platform
 * one along with the platform styling.
 */
export function Select({
  invalid,
  className,
  children,
  ...rest
}: ComponentPropsWithoutRef<'select'> & { invalid?: boolean }) {
  return (
    <div className={cn('relative', className)}>
      <select
        aria-invalid={invalid || undefined}
        className={controlClasses(invalid, undefined, 'h-9 cursor-pointer appearance-none pr-9')}
        {...rest}
      >
        {children}
      </select>
      <svg
        viewBox="0 0 16 16"
        aria-hidden="true"
        className="pointer-events-none absolute top-1/2 right-3 size-3.5 -translate-y-1/2 text-ink-3"
      >
        <path d="M4 6l4 4 4-4" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
      </svg>
    </div>
  );
}

/**
 * A filter select whose empty value means "no filter".
 *
 * Every list screen has three of these, and each one needs the same "All severities"
 * first option plus the same `value === '' ? undefined : value` on change. Written
 * once here, the pages stay about what they filter rather than how.
 */
export function FilterSelect<T extends string>({
  value,
  onChange,
  options,
  allLabel,
  label,
  className,
  format = (option) => option,
}: {
  value: T | undefined;
  onChange: (value: T | undefined) => void;
  options: readonly T[];
  /** "All severities". Shown for the unset state. */
  allLabel: string;
  /** Accessible name. There is no visible label on a filter row. */
  label: string;
  className?: string;
  format?: (option: T) => string;
}) {
  return (
    <Select
      aria-label={label}
      value={value ?? ''}
      onChange={(event) => onChange((event.target.value || undefined) as T | undefined)}
      className={cn('w-auto min-w-40', className)}
    >
      <option value="">{allLabel}</option>
      {options.map((option) => (
        <option key={option} value={option}>
          {format(option)}
        </option>
      ))}
    </Select>
  );
}

export function Checkbox({
  label,
  hint,
  className,
  id,
  ...rest
}: ComponentPropsWithoutRef<'input'> & { label: ReactNode; hint?: ReactNode }) {
  const generated = useId();
  const inputId = id ?? generated;

  return (
    <div className={cn('flex gap-3', className)}>
      <input
        id={inputId}
        type="checkbox"
        // accent-color styles the native control, which keeps the indeterminate state,
        // the touch target and the platform animation that a div-with-an-icon loses.
        className="mt-0.5 size-4 shrink-0 cursor-pointer rounded border-line-strong accent-brand"
        {...rest}
      />
      <div className="min-w-0">
        <label htmlFor={inputId} className="cursor-pointer text-sm text-ink">
          {label}
        </label>
        {hint ? <p className="mt-0.5 text-xs text-ink-2">{hint}</p> : null}
      </div>
    </div>
  );
}

/**
 * Label, control, hint, error.
 *
 * The control comes in as a render prop taking the ids it needs, which is the part
 * that makes the wiring impossible to skip:
 *
 * ```tsx
 * <Field label="Email" error={errors.email}>
 *   {(props) => <Input type="email" {...props} />}
 * </Field>
 * ```
 */
export function Field({
  label,
  hint,
  error,
  required,
  className,
  children,
}: {
  label: ReactNode;
  hint?: ReactNode;
  error?: string;
  required?: boolean;
  className?: string;
  children: (props: { id: string; 'aria-describedby'?: string; invalid?: boolean; required?: boolean }) => ReactNode;
}) {
  const id = useId();
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  const describedBy = cn(hint ? hintId : '', error ? errorId : '').trim() || undefined;

  return (
    <div className={cn('space-y-1.5', className)}>
      <label htmlFor={id} className="block text-xs font-medium text-ink-2">
        {label}
        {required ? (
          <span className="ml-1 text-bad" aria-hidden="true">
            *
          </span>
        ) : null}
      </label>

      {children({ id, 'aria-describedby': describedBy, invalid: Boolean(error), required })}

      {hint && !error ? (
        <p id={hintId} className="text-xs text-ink-3">
          {hint}
        </p>
      ) : null}

      {error ? (
        <p id={errorId} className="text-xs text-bad">
          {error}
        </p>
      ) : null}
    </div>
  );
}

/**
 * A failed submission, above the form.
 *
 * Takes the raw error rather than a string, so a page never has to unpack an
 * `ApiError` itself. `details` is rendered as a list when the backend sent one - it
 * holds one message per rejected field, without the field names, so it cannot be
 * attached to individual inputs and this is the only honest place to put it.
 */
export function FormError({ error, className }: { error: unknown; className?: string }) {
  if (!error) {
    return null;
  }

  const apiError = error instanceof ApiError ? error : null;
  const message = apiError?.message ?? (error instanceof Error ? error.message : 'Something went wrong.');
  const details = apiError?.details ?? [];

  return (
    <div
      role="alert"
      className={cn('rounded-lg border border-bad/40 bg-bad/10 px-3 py-2.5 text-sm text-bad', className)}
    >
      <p>{message}</p>
      {details.length > 0 ? (
        <ul className="mt-1.5 list-inside list-disc space-y-0.5 text-xs opacity-90">
          {details.map((detail) => (
            <li key={detail}>{detail}</li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}
