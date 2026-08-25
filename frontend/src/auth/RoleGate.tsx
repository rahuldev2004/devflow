import type { ReactNode } from 'react';

import type { Role } from '../types/api';
import { useAuth } from './useAuth';

/**
 * Hides part of a page from the wrong role.
 *
 * For controls rather than routes - the "Analyze" button, the members table's remove
 * column, the audit-log link in the sidebar. `ProtectedRoute` is the equivalent for a
 * whole screen.
 *
 * ```tsx
 * <RoleGate allow={['ADMIN', 'DEVELOPER']}>
 *   <Button onClick={analyze}>Analyze</Button>
 * </RoleGate>
 * ```
 *
 * The backend rejects the call regardless of what renders here. What this changes is
 * whether a VIEWER is shown a button whose only outcome is an error toast.
 *
 * A `fallback` is worth passing when the control's absence would be confusing on its
 * own - "Read-only access" says something, an empty space says nothing.
 */
export function RoleGate({
  allow,
  fallback = null,
  children,
}: {
  allow: readonly Role[];
  fallback?: ReactNode;
  children: ReactNode;
}) {
  const { hasRole } = useAuth();
  return <>{hasRole(...allow) ? children : fallback}</>;
}

/** Anything that changes state: ADMIN and DEVELOPER, not VIEWER. */
export function WriteGate({ fallback = null, children }: { fallback?: ReactNode; children: ReactNode }) {
  const { canWrite } = useAuth();
  return <>{canWrite ? children : fallback}</>;
}

/** Organisation-wide administration: webhook deliveries, the audit log, member roles. */
export function AdminGate({ fallback = null, children }: { fallback?: ReactNode; children: ReactNode }) {
  const { isAdmin } = useAuth();
  return <>{isAdmin ? children : fallback}</>;
}
