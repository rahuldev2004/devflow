import { useContext } from 'react';

import { AuthContext } from './authContext';
import type { AuthState } from './authContext';

/**
 * Reads the session.
 *
 * Throws rather than returning a default when there is no provider above. A
 * fallback object would make every component render as though nobody were signed
 * in, which looks like an auth bug anywhere except where the actual mistake is.
 */
export function useAuth(): AuthState {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth() was called outside <AuthProvider>.');
  }
  return context;
}
