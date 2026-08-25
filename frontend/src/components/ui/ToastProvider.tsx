import { useCallback, useMemo, useRef, useState } from 'react';
import type { ReactNode } from 'react';

import { cn } from '../../lib/cn';
import { ApiError } from '../../lib/http';
import { ToastContext } from './toastContext';
import type { Toast, ToastApi, ToastVariant } from './toastContext';

/**
 * Transient confirmations and failures.
 *
 * Every mutation in this app is a background action with a delayed effect - queue an
 * analysis, sync a repository, triage a finding - and without a toast the only feedback
 * is a number that changes somewhere else on the page a second later.
 *
 * Timings differ by variant on purpose: a success is a receipt and four seconds is
 * plenty, while an error is something the user may need to read twice and possibly
 * copy, so it stays for eight and can be dismissed but is never in the way.
 */

const DURATION: Record<ToastVariant, number> = {
  success: 4000,
  info: 5000,
  error: 8000,
};

const STYLES: Record<ToastVariant, string> = {
  success: 'border-good/40 bg-good/10 text-good',
  info: 'border-info/40 bg-info/10 text-info',
  error: 'border-bad/40 bg-bad/10 text-bad',
};

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);

  /**
   * A counter rather than a timestamp. Two toasts raised in the same millisecond -
   * which is exactly what a `Promise.all` of two failed requests produces - would share
   * a key, and React would drop one of them.
   */
  const nextId = useRef(1);

  const dismiss = useCallback((id: number) => {
    setToasts((current) => current.filter((toast) => toast.id !== id));
  }, []);

  const show = useCallback(
    (toast: Omit<Toast, 'id'>) => {
      const id = nextId.current;
      nextId.current += 1;

      setToasts((current) => {
        const next = [...current, { ...toast, id }];
        // Three at a time. A stack that grows without limit covers the page it is
        // reporting on, and the older ones are the less interesting ones.
        return next.length > 3 ? next.slice(next.length - 3) : next;
      });

      window.setTimeout(() => dismiss(id), DURATION[toast.variant]);
    },
    [dismiss],
  );

  const api = useMemo<ToastApi>(
    () => ({
      show,
      dismiss,
      success: (title, description) => show({ variant: 'success', title, description }),
      info: (title, description) => show({ variant: 'info', title, description }),
      error: (error, title) => {
        const apiError = error instanceof ApiError ? error : null;
        const message = apiError?.message ?? (error instanceof Error ? error.message : String(error));
        show({
          variant: 'error',
          title: title ?? (apiError?.isNetwork ? 'Cannot reach the API' : 'Something went wrong'),
          description: message,
        });
      },
    }),
    [dismiss, show],
  );

  return (
    <ToastContext.Provider value={api}>
      {children}
      <ToastViewport toasts={toasts} onDismiss={dismiss} />
    </ToastContext.Provider>
  );
}

function ToastViewport({ toasts, onDismiss }: { toasts: Toast[]; onDismiss: (id: number) => void }) {
  return (
    <div
      // polite, not assertive: these announce after whatever the user is reading,
      // rather than interrupting it mid-sentence.
      aria-live="polite"
      aria-atomic="false"
      className="pointer-events-none fixed inset-x-0 bottom-0 z-50 flex flex-col items-center gap-2 p-4 sm:items-end"
    >
      {toasts.map((toast) => (
        <div
          key={toast.id}
          role={toast.variant === 'error' ? 'alert' : 'status'}
          className={cn(
            'animate-rise pointer-events-auto flex w-full max-w-sm items-start gap-3 rounded-lg border px-4 py-3 shadow-lg backdrop-blur-sm',
            STYLES[toast.variant],
          )}
        >
          <div className="min-w-0 flex-1">
            <p className="text-sm font-semibold">{toast.title}</p>
            {toast.description ? (
              <p className="mt-0.5 text-xs break-words opacity-90">{toast.description}</p>
            ) : null}
          </div>
          <button
            type="button"
            onClick={() => onDismiss(toast.id)}
            aria-label="Dismiss"
            className="-m-1 shrink-0 rounded p-1 opacity-60 transition-opacity hover:opacity-100"
          >
            <svg viewBox="0 0 16 16" className="size-3.5" aria-hidden="true">
              <path d="M4 4l8 8M12 4l-8 8" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
            </svg>
          </button>
        </div>
      ))}
    </div>
  );
}
