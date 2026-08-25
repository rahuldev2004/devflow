import type { ComponentPropsWithoutRef, ReactNode } from 'react';
import { Link } from 'react-router-dom';
import type { LinkProps } from 'react-router-dom';

import { cn } from '../../lib/cn';

/**
 * The button, and its link twin.
 *
 * No focus styling here: `index.css` puts a `:focus-visible` ring on everything
 * focusable, once, so a component cannot forget it and no two components disagree
 * about what focus looks like.
 */

export type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger';
export type ButtonSize = 'sm' | 'md' | 'lg';

const BASE =
  'inline-flex items-center justify-center gap-2 whitespace-nowrap rounded-lg font-medium transition-colors select-none disabled:pointer-events-none disabled:opacity-45';

const VARIANTS: Record<ButtonVariant, string> = {
  // Hover darkens rather than brightens. The label is white, and `brand-bright` is
  // the text step - filling a button with it drops the label to 2.9:1.
  primary: 'bg-brand text-white hover:bg-brand-deep',
  secondary: 'border border-line-strong bg-raised text-ink hover:border-brand hover:text-brand-bright',
  ghost: 'text-ink-2 hover:bg-raised hover:text-ink',
  danger: 'border border-bad/40 bg-bad/10 text-bad hover:bg-bad/20',
};

const SIZES: Record<ButtonSize, string> = {
  sm: 'h-8 px-3 text-xs',
  md: 'h-9 px-4 text-sm',
  lg: 'h-11 px-6 text-sm',
};

export function buttonClasses(variant: ButtonVariant = 'secondary', size: ButtonSize = 'md', className?: string) {
  return cn(BASE, VARIANTS[variant], SIZES[size], className);
}

interface ButtonProps extends ComponentPropsWithoutRef<'button'> {
  variant?: ButtonVariant;
  size?: ButtonSize;
  /** Replaces the label with a spinner and disables the button. */
  loading?: boolean;
  /** Rendered before the label. An 18px SVG fits the medium size without adjustment. */
  icon?: ReactNode;
}

export function Button({
  variant = 'secondary',
  size = 'md',
  loading = false,
  icon,
  className,
  children,
  disabled,
  type = 'button',
  ...rest
}: ButtonProps) {
  return (
    <button
      // Explicitly not "submit". A bare <button> inside a <form> submits it, which is
      // how a "Show password" toggle ends up posting a half-filled login form.
      type={type}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      className={buttonClasses(variant, size, className)}
      {...rest}
    >
      {loading ? (
        <>
          <Spin />
          {/* The label stays, greyed by the disabled state. Swapping it for a bare
              spinner makes the button change width mid-click. */}
          <span className="opacity-70">{children}</span>
        </>
      ) : (
        <>
          {icon}
          {children}
        </>
      )}
    </button>
  );
}

/** A link that looks like a button. Separate component, because a disabled anchor is not a thing. */
export function ButtonLink({
  variant = 'secondary',
  size = 'md',
  className,
  children,
  ...rest
}: LinkProps & { variant?: ButtonVariant; size?: ButtonSize }) {
  return (
    <Link className={buttonClasses(variant, size, className)} {...rest}>
      {children}
    </Link>
  );
}

/** An external link that looks like a button - release notes, GitHub, the API docs. */
export function ButtonAnchor({
  variant = 'secondary',
  size = 'md',
  className,
  children,
  ...rest
}: ComponentPropsWithoutRef<'a'> & { variant?: ButtonVariant; size?: ButtonSize }) {
  return (
    <a
      // noreferrer alongside noopener: without it the target page learns which of our
      // screens the user came from, which for a findings page is a leak of its own.
      rel="noreferrer"
      target="_blank"
      className={buttonClasses(variant, size, className)}
      {...rest}
    >
      {children}
    </a>
  );
}

function Spin() {
  return (
    <span
      className="size-3.5 animate-spin rounded-full border-2 border-current/30 border-t-current"
      aria-hidden="true"
    />
  );
}
