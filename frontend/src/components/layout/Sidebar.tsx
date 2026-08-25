import { NavLink } from 'react-router-dom';

import { useAuth } from '../../auth/useAuth';
import { cn } from '../../lib/cn';
import { Icon, Logo } from './Icon';
import { NAV } from './nav';
import type { NavItem } from './nav';

/**
 * The primary navigation.
 *
 * Rendered once by {@link AppShell} and shown two ways: fixed beside the content from
 * `lg` up, and inside a drawer below it. Both use this same component, so a link
 * added to `nav.ts` appears in both without anyone remembering to.
 *
 * Active state comes from `NavLink`'s prefix match rather than an equality check, so
 * `/repositories/:id` keeps "Repositories" lit. That is the honest answer to "where am
 * I" - a detail page is not a place of its own in this navigation.
 */

// Complete class strings per state rather than a base plus an override: `cn` joins,
// it does not merge, so `text-ink-2` and `text-ink` together would leave the winner
// to the stylesheet's order.
const LINK = 'flex items-center gap-3 rounded-lg px-3 py-2 text-sm transition-colors';
const LINK_IDLE = 'text-ink-2 hover:bg-raised hover:text-ink';
const LINK_ACTIVE = 'bg-brand/15 font-medium text-ink';

export function Sidebar({ onNavigate }: { onNavigate?: () => void }) {
  const { hasRole } = useAuth();

  /** A link with a `roles` field is dropped when the user holds none of them. */
  const visible = (item: NavItem) => !item.roles || hasRole(...item.roles);

  const sections = NAV.map((section) => ({ ...section, items: section.items.filter(visible) })).filter(
    (section) => section.items.length > 0,
  );

  return (
    <div className="flex h-full flex-col border-r border-line bg-surface">
      <div className="flex h-16 shrink-0 items-center px-5">
        {/* The logo goes to the dashboard, not to `/`. For a signed-in user the
            landing page is not somewhere they were trying to get to. */}
        <NavLink to="/dashboard" onClick={onNavigate} aria-label="DevFlow, back to dashboard">
          <Logo />
        </NavLink>
      </div>

      <nav aria-label="Main" className="flex-1 overflow-y-auto px-3 pb-6">
        {sections.map((section, index) => (
          <div key={section.label ?? 'main'} className={index > 0 ? 'mt-6' : ''}>
            {section.label ? (
              <h2 className="px-3 pb-2 text-[11px] font-semibold tracking-widest text-ink-3 uppercase">
                {section.label}
              </h2>
            ) : null}

            <ul className="space-y-0.5">
              {section.items.map((item) => (
                <li key={item.to}>
                  <NavLink
                    to={item.to}
                    onClick={onNavigate}
                    className={({ isActive }) => cn(LINK, isActive ? LINK_ACTIVE : LINK_IDLE)}
                  >
                    {({ isActive }) => (
                      <>
                        <Icon
                          path={item.icon}
                          className={isActive ? 'text-brand-bright' : 'text-ink-3'}
                        />
                        <span className="truncate-flex">{item.label}</span>
                      </>
                    )}
                  </NavLink>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </nav>
    </div>
  );
}
