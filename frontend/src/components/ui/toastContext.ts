import { createContext } from 'react';

/**
 * The toast API, separated from its provider so that Fast Refresh keeps working
 * (same reason as `authContext.ts`).
 */

export type ToastVariant = 'success' | 'error' | 'info';

export interface Toast {
  id: number;
  variant: ToastVariant;
  title: string;
  description?: string;
}

export interface ToastApi {
  show: (toast: Omit<Toast, 'id'>) => void;
  success: (title: string, description?: string) => void;
  info: (title: string, description?: string) => void;

  /**
   * Reports a failure.
   *
   * Takes the raw error rather than a message, because every call site otherwise
   * writes the same `error instanceof ApiError ? error.message : 'Something went
   * wrong'` - and the ones that forget show `[object Object]`.
   */
  error: (error: unknown, title?: string) => void;

  dismiss: (id: number) => void;
}

export const ToastContext = createContext<ToastApi | undefined>(undefined);
