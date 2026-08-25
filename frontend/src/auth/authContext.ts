import { createContext } from 'react';

import type { LoginRequest, RegisterRequest, Role, UserResponse } from '../types/api';

/**
 * The auth context object and its type, with no component in the file.
 *
 * Split out from {@link AuthProvider} on purpose. A module that exports both a
 * component and a value cannot be hot-replaced as a component module, so Fast
 * Refresh falls back to a full reload on every edit - and `react-refresh` warns
 * about exactly this. Two small files buy a working dev loop.
 */

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous';

export interface AuthState {
  /** The signed-in user, or null. Never partially filled. */
  user: UserResponse | null;

  /**
   * `loading` only while a stored token is being checked against the API. With no
   * token at all the answer is `anonymous` immediately - there is nothing to wait
   * for, and a spinner in that case delays the login screen for no reason.
   */
  status: AuthStatus;

  login: (body: LoginRequest) => Promise<UserResponse>;
  register: (body: RegisterRequest) => Promise<UserResponse>;

  /** Second half of the GitHub handoff: the `?code=` from the callback URL. */
  completeOAuth: (code: string) => Promise<UserResponse>;

  logout: () => void;

  /** True when the user holds any of the given roles. No roles given is false. */
  hasRole: (...roles: Role[]) => boolean;

  /**
   * Whether this user may change anything: connect a repository, trigger an
   * analysis, triage a finding. VIEWER may not, and the backend enforces it - this
   * only decides whether to render a button that would be refused.
   */
  canWrite: boolean;

  isAdmin: boolean;
}

/**
 * Undefined until a provider supplies a value, which is what lets `useAuth` throw a
 * useful error instead of handing back a default object whose `user` is
 * permanently null.
 */
export const AuthContext = createContext<AuthState | undefined>(undefined);
