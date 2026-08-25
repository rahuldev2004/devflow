import { useEffect, useState } from 'react';
import { Outlet, useLocation } from 'react-router-dom';

import { Sidebar } from './Sidebar';
import { Topbar } from './Topbar';

/**
 * The frame every signed-in screen renders inside.
 *
 * Mounted as a layout route under `ProtectedRoute`, so by the time this renders the
 * session is known and `Sidebar` can filter links by role without a null check.
 *
 * Two presentations of one navigation: a fixed rail from `lg` up, and a drawer below
 * it. The drawer is rendered only while open - a permanently mounted one is a second
 * `<nav aria-label="Main">` in the accessibility tree, and screen readers announce both.
 */
export function AppShell() {
  const [open, setOpen] = useState(false);
  const { pathname } = useLocation();

  // Closes on any navigation, not just on a click in the drawer: the back button also
  // changes the page, and leaving the drawer over the new one looks like a stuck overlay.
  useEffect(() => setOpen(false), [pathname]);

  useEffect(() => {
    if (!open) {
      return;
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false);
      }
    };
    document.addEventListener('keydown', onKeyDown);

    // The page behind a full-height overlay must not scroll, or a swipe moves the
    // content the user cannot see instead of the drawer they are looking at.
    const previous = document.body.style.overflow;
    document.body.style.overflow = 'hidden';

    return () => {
      document.removeEventListener('keydown', onKeyDown);
      document.body.style.overflow = previous;
    };
  }, [open]);

  return (
    <div className="min-h-dvh bg-canvas">
      {/* First focusable thing on the page. Past the eight navigation links is a long
          way to tab when the findings table is what you came for. */}
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:fixed focus:top-3 focus:left-3 focus:z-50 focus:rounded-lg focus:bg-brand focus:px-4 focus:py-2 focus:text-sm focus:font-medium focus:text-white"
      >
        Skip to content
      </a>

      <div className="hidden lg:fixed lg:inset-y-0 lg:left-0 lg:z-40 lg:block lg:w-64">
        <Sidebar />
      </div>

      {open ? (
        <div className="fixed inset-0 z-50 lg:hidden" role="dialog" aria-modal="true" aria-label="Navigation">
          <button
            type="button"
            aria-label="Close navigation"
            onClick={() => setOpen(false)}
            className="animate-fade absolute inset-0 h-full w-full bg-black/60"
          />
          <div className="animate-fade absolute inset-y-0 left-0 w-72 max-w-[85vw] shadow-2xl shadow-black/60">
            <Sidebar onNavigate={() => setOpen(false)} />
          </div>
        </div>
      ) : null}

      <div className="lg:pl-64">
        <Topbar onOpenSidebar={() => setOpen(true)} sidebarOpen={open} />

        <main id="main" className="px-4 py-6 sm:px-6 lg:px-8">
          {/* Capped rather than full-bleed. A findings table stretched across 2560px
              puts the severity in one corner and the file path in the other. */}
          <div className="mx-auto w-full max-w-[1440px]">
            <Outlet />
          </div>
        </main>
      </div>
    </div>
  );
}
