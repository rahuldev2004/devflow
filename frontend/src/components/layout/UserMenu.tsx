import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import { useAuth } from '../../auth/useAuth';
import { RoleBadge } from '../ui/Badge';
import { Avatar } from '../ui/Avatar';

/**
 * The account menu in the top-right.
 *
 * A disclosure, not an ARIA menu. `role="menu"` obliges arrow-key navigation, typeahead
 * and a focus trap, and gets it wrong more often than not; three links in normal tab
 * order behave correctly in every screen reader without any of that. So: a button that
 * reports `aria-expanded`, and ordinary links inside.
 */
export function UserMenu() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const shell = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) {
      return;
    }
    const onPointerDown = (event: PointerEvent) => {
      if (!shell.current?.contains(event.target as Node)) {
        setOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false);
      }
    };
    // `pointerdown`, not `click`: a click closes only after the press completes, so
    // dragging out of the menu leaves it open under the cursor.
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  if (!user) {
    return null;
  }

  const signOut = () => {
    setOpen(false);
    logout();
    // Sent to the login screen explicitly rather than left to `ProtectedRoute`. Its
    // redirect attaches the page you were on, which would send you straight back there
    // on the next sign-in - correct for an expired session, wrong for a deliberate one.
    navigate('/login', { replace: true });
  };

  return (
    <div ref={shell} className="relative">
      <button
        type="button"
        aria-expanded={open}
        aria-haspopup="true"
        onClick={() => setOpen((was) => !was)}
        className="flex items-center gap-2 rounded-lg py-1 pr-2 pl-1 transition-colors hover:bg-raised"
      >
        <Avatar name={user.name} src={user.avatarUrl} size="sm" />
        <span className="hidden max-w-32 truncate-flex text-sm text-ink sm:block">{user.name}</span>
        <svg viewBox="0 0 24 24" width={14} height={14} fill="none" stroke="currentColor" strokeWidth={2} aria-hidden="true" className="text-ink-3">
          <path d="M6 9l6 6 6-6" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      </button>

      {open ? (
        <div className="animate-fade absolute right-0 z-40 mt-2 w-60 overflow-hidden rounded-xl border border-line-strong bg-raised shadow-xl shadow-black/40">
          <div className="border-b border-line px-4 py-3">
            <p className="truncate-flex text-sm font-medium text-ink">{user.name}</p>
            <p className="truncate-flex text-xs text-ink-3">{user.email}</p>
            <RoleBadge role={user.role} className="mt-2" />
          </div>

          <div className="p-1.5">
            <Link
              to="/settings"
              onClick={() => setOpen(false)}
              className="block rounded-lg px-2.5 py-2 text-sm text-ink-2 transition-colors hover:bg-surface hover:text-ink"
            >
              Settings
            </Link>
            <button
              type="button"
              onClick={signOut}
              className="block w-full rounded-lg px-2.5 py-2 text-left text-sm text-ink-2 transition-colors hover:bg-surface hover:text-bad"
            >
              Sign out
            </button>
          </div>
        </div>
      ) : null}
    </div>
  );
}
