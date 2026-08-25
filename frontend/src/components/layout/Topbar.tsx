import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';

import { authApi } from '../../lib/api';
import { qk } from '../../lib/queryClient';
import { LogoMark } from './Icon';
import { UserMenu } from './UserMenu';

/**
 * The bar above the content.
 *
 * Carries no page title. Every page renders its own `<h1>` in its own header, and a
 * second title up here would either duplicate it or - worse - drift out of step with
 * it after a rename.
 */
export function Topbar({
  onOpenSidebar,
  sidebarOpen,
}: {
  onOpenSidebar: () => void;
  sidebarOpen: boolean;
}) {
  return (
    <header className="sticky top-0 z-30 flex h-16 shrink-0 items-center gap-3 border-b border-line bg-canvas/85 px-4 backdrop-blur sm:px-6">
      <button
        type="button"
        onClick={onOpenSidebar}
        aria-label="Open navigation"
        // `aria-expanded` and no `aria-controls`: the drawer exists only while open, and
        // pointing at an id that is not in the document is worse than not pointing.
        aria-expanded={sidebarOpen}
        className="-ml-1 inline-flex size-9 items-center justify-center rounded-lg text-ink-2 transition-colors hover:bg-raised hover:text-ink lg:hidden"
      >
        <svg viewBox="0 0 24 24" width={20} height={20} fill="none" stroke="currentColor" strokeWidth={1.75} aria-hidden="true">
          <path d="M4 7h16M4 12h16M4 17h16" strokeLinecap="round" />
        </svg>
      </button>

      {/* The mark, only where the sidebar is hidden - below `lg` there is otherwise
          nothing on screen saying which app this is. */}
      <Link to="/dashboard" aria-label="DevFlow, back to dashboard" className="lg:hidden">
        <LogoMark size={26} />
      </Link>

      <div className="flex flex-1 items-center justify-end gap-3">
        <ModePill />
        <UserMenu />
      </div>
    </header>
  );
}

/**
 * Says out loud when the data is generated rather than fetched.
 *
 * Without this the app is indistinguishable from one wired to a real GitHub org, and
 * a reader would reasonably conclude the pull requests on the dashboard are theirs.
 * It names which half is mocked, because the two are configured separately - a live
 * GitHub with a mocked reviewer is a normal way to run this.
 */
function ModePill() {
  const { data } = useQuery({
    queryKey: qk.auth.providers(),
    queryFn: authApi.providers,
    // Server configuration. It cannot change while the tab is open, so refetching it
    // is a request that can only ever return the same answer.
    staleTime: Infinity,
    retry: false,
  });

  if (!data) {
    return null;
  }

  const mocked: string[] = [];
  if (!data.liveGitHub) {
    mocked.push('GitHub');
  }
  if (!data.liveAi) {
    mocked.push('AI');
  }
  if (mocked.length === 0) {
    return null;
  }

  return (
    <span
      title={`${mocked.join(' and ')} responses are generated locally. No external API keys are configured.`}
      className="hidden items-center gap-1.5 rounded-md border border-info/40 bg-info/10 px-2 py-0.5 text-[11px] leading-5 font-semibold text-info sm:inline-flex"
    >
      <span className="size-1.5 shrink-0 rounded-full bg-info" aria-hidden="true" />
      Demo data
      <span className="sr-only">: {mocked.join(' and ')} are mocked</span>
    </span>
  );
}
