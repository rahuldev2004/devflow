import { useContext } from 'react';

import { ToastContext } from './toastContext';
import type { ToastApi } from './toastContext';

/** Raises toasts. Throws without a `ToastProvider` above, rather than silently doing nothing. */
export function useToast(): ToastApi {
  const context = useContext(ToastContext);
  if (!context) {
    throw new Error('useToast() was called outside <ToastProvider>.');
  }
  return context;
}
