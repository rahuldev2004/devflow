import { useEffect, useRef } from 'react';
import type { ReactNode } from 'react';

import { cn } from '../../lib/cn';
import { Button } from './Button';

/**
 * A modal, built on the native `<dialog>`.
 *
 * `showModal()` gives four things for free that a div-with-a-fixed-position does not:
 * focus moves into the dialog and is trapped there, the rest of the page becomes
 * inert to the screen reader, Escape closes it, and it renders in the top layer so no
 * `z-index` on the page can cover it. Every one of those is a bug in the hand-rolled
 * version, and three of them are invisible to anyone testing with a mouse.
 *
 * The cost is that opening is imperative, so the `open` prop is synced in an effect.
 */

const WIDTHS = {
  sm: 'max-w-sm',
  md: 'max-w-lg',
  lg: 'max-w-2xl',
} as const;

export function Modal({
  open,
  onClose,
  title,
  description,
  footer,
  size = 'md',
  children,
}: {
  open: boolean;
  onClose: () => void;
  title: ReactNode;
  description?: ReactNode;
  footer?: ReactNode;
  size?: keyof typeof WIDTHS;
  children?: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) {
      return;
    }
    // Guarded both ways: calling showModal() on an open dialog throws, and close() on
    // a closed one fires a spurious close event.
    if (open && !dialog.open) {
      dialog.showModal();
    } else if (!open && dialog.open) {
      dialog.close();
    }
  }, [open]);

  return (
    <dialog
      ref={ref}
      // The native cancel event is Escape. Preventing it and calling onClose keeps
      // React the single owner of `open` - otherwise the element closes itself and the
      // prop still says it is open, so it cannot be reopened.
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      onClose={onClose}
      onClick={(event) => {
        // The dialog element fills the viewport; its child does not. A click that lands
        // on the element itself is a click on the backdrop.
        if (event.target === ref.current) {
          onClose();
        }
      }}
      className={cn(
        'm-auto w-[calc(100%-2rem)] rounded-xl border border-line bg-surface p-0 text-ink shadow-2xl',
        'backdrop:bg-black/60 backdrop:backdrop-blur-sm',
        WIDTHS[size],
      )}
    >
      <div className="flex items-start justify-between gap-4 border-b border-line px-5 py-4">
        <div className="min-w-0">
          <h2 className="text-sm font-semibold text-ink">{title}</h2>
          {description ? <p className="mt-1 text-xs text-ink-2">{description}</p> : null}
        </div>
        <button
          type="button"
          onClick={onClose}
          aria-label="Close"
          className="-m-1 shrink-0 rounded-md p-1 text-ink-3 transition-colors hover:bg-raised hover:text-ink"
        >
          <svg viewBox="0 0 16 16" className="size-4" aria-hidden="true">
            <path d="M4 4l8 8M12 4l-8 8" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
          </svg>
        </button>
      </div>

      {children ? <div className="px-5 py-4">{children}</div> : null}

      {footer ? (
        <div className="flex flex-wrap items-center justify-end gap-2 border-t border-line px-5 py-3">{footer}</div>
      ) : null}
    </dialog>
  );
}

/**
 * "Are you sure?" for the two actions that lose something: disconnecting a repository
 * and removing a webhook.
 *
 * Not used for anything reversible. A confirmation on a safe action trains the user to
 * dismiss confirmations, which is how the dangerous one gets waved through.
 */
export function ConfirmDialog({
  open,
  onClose,
  onConfirm,
  title,
  description,
  confirmLabel = 'Confirm',
  loading = false,
  destructive = true,
}: {
  open: boolean;
  onClose: () => void;
  onConfirm: () => void;
  title: ReactNode;
  description?: ReactNode;
  confirmLabel?: string;
  loading?: boolean;
  destructive?: boolean;
}) {
  return (
    <Modal
      open={open}
      onClose={onClose}
      title={title}
      description={description}
      size="sm"
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={loading}>
            Cancel
          </Button>
          <Button variant={destructive ? 'danger' : 'primary'} loading={loading} onClick={onConfirm}>
            {confirmLabel}
          </Button>
        </>
      }
    />
  );
}
