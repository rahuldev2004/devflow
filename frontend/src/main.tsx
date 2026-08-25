import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClientProvider } from '@tanstack/react-query';
import { BrowserRouter } from 'react-router-dom';

import { App } from './App';
import { AuthProvider } from './auth/AuthProvider';
import { ToastProvider } from './components/ui/ToastProvider';
import { queryClient } from './lib/queryClient';
import './index.css';

/**
 * Provider order, outermost first, and each one is where it is for a reason:
 *
 *   QueryClientProvider - `AuthProvider` holds the session as a query, so the client
 *                         has to exist above it.
 *   ToastProvider       - so a failed mutation anywhere below can report itself.
 *   AuthProvider        - above the router: the session is not a function of the URL,
 *                         and re-running it on navigation would refetch `/auth/me` on
 *                         every page change.
 *   BrowserRouter       - innermost, so `ProtectedRoute` can read both the session and
 *                         the location.
 */

const root = document.getElementById('root');
if (!root) {
  // Thrown rather than logged. A missing mount point means the HTML shell and the
  // bundle disagree, and a silent no-op renders a blank dark page with no explanation.
  throw new Error('#root is missing from index.html');
}

createRoot(root).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <AuthProvider>
          <BrowserRouter>
            <App />
          </BrowserRouter>
        </AuthProvider>
      </ToastProvider>
    </QueryClientProvider>
  </StrictMode>,
);
