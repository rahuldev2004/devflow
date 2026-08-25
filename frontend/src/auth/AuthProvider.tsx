import { useCallback, useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';

import { authApi } from '../lib/api';
import { onUnauthorized, readToken, writeToken } from '../lib/http';
import { qk } from '../lib/queryClient';
import type { AuthResponse, LoginRequest, RegisterRequest, Role, UserResponse } from '../types/api';
import { AuthContext } from './authContext';
import type { AuthState, AuthStatus } from './authContext';

/**
 * Holds the session for the whole app.
 *
 * The token lives in `localStorage` (see `http.ts` for why, and what that costs);
 * the user behind it is a query, not state. That distinction matters: a token is a
 * string the browser kept, and the only way to find out whether it is still valid is
 * to ask the API. So on a cold load with a stored token this fetches
 * `GET /api/auth/me`, and treats a rejection as "signed out" rather than trusting
 * what it found on disk.
 *
 * Must be mounted inside `QueryClientProvider`.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();

  /**
   * Mirrors the stored token in React state, so that writing it re-renders.
   * `localStorage` is not reactive; without this, signing in would update the API
   * client and leave the UI on the login screen.
   */
  const [token, setToken] = useState<string | null>(() => readToken());

  const {
    data: user,
    isError,
  } = useQuery({
    queryKey: qk.auth.me(),
    queryFn: authApi.me,
    enabled: token !== null,

    /**
     * Five minutes. The user's name and role do not change while they read a page,
     * and this query sits above the router - refetching it would blank the app.
     */
    staleTime: 5 * 60_000,

    /**
     * No retries. A 401 here means the token is finished, and asking twice more
     * only delays the login screen. Network failures are the one case this gets
     * wrong, and the reload it costs is cheaper than a false "signed in".
     */
    retry: false,
  });

  /**
   * Discards everything from the previous session.
   *
   * `clear()` rather than invalidation, and it is a privacy requirement rather than
   * tidiness: the cache holds the last user's repositories, findings and audit rows.
   * Left in place, the next person to sign in on this browser sees them for the
   * moment before their own data arrives.
   */
  const reset = useCallback(() => {
    setToken(null);
    queryClient.clear();
  }, [queryClient]);

  /** Session expiry, reported by the response interceptor. It has already cleared the token. */
  useEffect(() => onUnauthorized(reset), [reset]);

  const applyAuth = useCallback(
    (auth: AuthResponse): UserResponse => {
      writeToken(auth.token);
      // Clear first, then seed: the other order would wipe the user we just set.
      queryClient.clear();
      queryClient.setQueryData(qk.auth.me(), auth.user);
      setToken(auth.token);
      return auth.user;
    },
    [queryClient],
  );

  const login = useCallback(
    async (body: LoginRequest) => applyAuth(await authApi.login(body)),
    [applyAuth],
  );

  const register = useCallback(
    async (body: RegisterRequest) => applyAuth(await authApi.register(body)),
    [applyAuth],
  );

  const completeOAuth = useCallback(
    async (code: string) => applyAuth(await authApi.exchangeOAuthCode(code)),
    [applyAuth],
  );

  const logout = useCallback(() => {
    writeToken(null);
    reset();
  }, [reset]);

  const value = useMemo<AuthState>(() => {
    const current = user ?? null;

    const status: AuthStatus =
      token === null || isError ? 'anonymous' : current ? 'authenticated' : 'loading';

    return {
      user: current,
      status,
      login,
      register,
      completeOAuth,
      logout,
      hasRole: (...roles: Role[]) => current != null && roles.includes(current.role),
      canWrite: current?.role === 'ADMIN' || current?.role === 'DEVELOPER',
      isAdmin: current?.role === 'ADMIN',
    };
  }, [completeOAuth, isError, login, logout, register, token, user]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
