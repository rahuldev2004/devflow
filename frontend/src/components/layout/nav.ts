import type { Role } from '../../types/api';

/**
 * Every destination in the signed-in app, in the order the sidebar shows them.
 *
 * Data rather than JSX so that two things stay honest. The role a link needs is a
 * field, not a `<AdminGate>` wrapped around markup - which means the sidebar can
 * count how many links a VIEWER actually gets and skip an empty section header. And
 * the icon is a path string, so the whole navigation costs one `<svg>` component and
 * no icon dependency.
 *
 * Paths are matched by prefix, deliberately: `/repositories/:id` should light up
 * "Repositories", because that is where the user is.
 */

export interface NavItem {
  to: string;
  label: string;
  /** An SVG path `d`, drawn stroked in a 24x24 box. See {@link Icon}. */
  icon: string;
  /** Omitted means every signed-in user. The backend checks this too. */
  roles?: readonly Role[];
}

export interface NavSection {
  /** Absent for the first group - a header above the first item is noise. */
  label?: string;
  items: readonly NavItem[];
}

export const ICONS = {
  dashboard: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z',

  repositories: 'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',

  pullRequests:
    'M7 8v8M5 6a2 2 0 1 0 4 0 2 2 0 1 0-4 0M5 18a2 2 0 1 0 4 0 2 2 0 1 0-4 0' +
    'M15 18a2 2 0 1 0 4 0 2 2 0 1 0-4 0M17 16V9a3 3 0 0 0-3-3h-3M13 3l-2 3 2 3',

  reviews: 'M6 3h8l4 4v14H6zM14 3v4h4M9 13l2.5 2.5L15 11',

  security: 'M12 3l8 3v6c0 4.5-3.2 7.7-8 9-4.8-1.3-8-4.5-8-9V6zM9 12l2 2 4-4',

  analytics: 'M3 20h18M5 20v-6M11 20V6M17 20v-9',

  team:
    'M3 20v-1a4 4 0 0 1 4-4h3a4 4 0 0 1 4 4v1M6 7a2.5 2.5 0 1 0 5 0 2.5 2.5 0 1 0-5 0' +
    'M16 20v-1a4 4 0 0 0-1.8-3.3M15 7.3a2.5 2.5 0 0 1 0 4.4',

  audit: 'M8 4h8a1 1 0 0 1 1 1v15H7V5a1 1 0 0 1 1-1zM10 9h4M10 13h4M10 17h2',

  settings: 'M4 7h10M18 7h2M4 17h4M12 17h8M14 5v4M8 15v4',
} as const;

export const NAV: readonly NavSection[] = [
  {
    items: [
      { to: '/dashboard', label: 'Dashboard', icon: ICONS.dashboard },
      { to: '/repositories', label: 'Repositories', icon: ICONS.repositories },
      { to: '/pull-requests', label: 'Pull requests', icon: ICONS.pullRequests },
      { to: '/reviews', label: 'Code reviews', icon: ICONS.reviews },
      { to: '/security', label: 'Security', icon: ICONS.security },
    ],
  },
  {
    label: 'Insights',
    items: [
      { to: '/analytics', label: 'Analytics', icon: ICONS.analytics },
      { to: '/team', label: 'Team', icon: ICONS.team },
    ],
  },
  {
    label: 'Administration',
    items: [
      // ADMIN only, and the section header disappears with it rather than sitting
      // above nothing.
      { to: '/audit', label: 'Audit log', icon: ICONS.audit, roles: ['ADMIN'] },
      { to: '/settings', label: 'Settings', icon: ICONS.settings },
    ],
  },
];
