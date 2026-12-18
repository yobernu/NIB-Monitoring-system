import { LayoutDashboard, ArrowLeftRight, ScrollText, Server, BellRing, Siren, Users, FileLock2, FolderInput, Archive, Settings } from 'lucide-react';

/** Route path for each tab id produced by auth/permissions.visibleTabs(). */
export const TAB_PATHS = Object.freeze({
  dashboard: '/',
  transactions: '/transactions',
  logs: '/logs',
  servers: '/servers',
  alerts: '/alerts',
  incidents: '/incidents',
  ingestion: '/ingestion',
  users: '/users',
  audit: '/audit',
  retention: '/retention',
  settings: '/settings',
});

export const TAB_TITLES = Object.freeze({
  dashboard: 'Overview',
  transactions: 'Transactions',
  logs: 'Logs',
  servers: 'Servers',
  alerts: 'Alerts',
  incidents: 'Incidents',
  ingestion: 'Ingestion',
  users: 'Users & Roles',
  audit: 'PII audit log',
  retention: 'Data retention',
  settings: 'Settings',
});

/** Sidebar sections (reference layout: grouped menu). Items appear only when the tab is permitted. */
export const NAV_GROUPS = Object.freeze([
  {
    id: 'monitoring',
    label: 'Monitoring',
    items: [
      { tab: 'dashboard', label: 'Overview', icon: LayoutDashboard },
      { tab: 'transactions', label: 'Transactions', icon: ArrowLeftRight },
      { tab: 'logs', label: 'Logs', icon: ScrollText },
      { tab: 'servers', label: 'Servers', icon: Server },
    ],
  },
  {
    id: 'operations',
    label: 'Operations',
    items: [
      { tab: 'alerts', label: 'Alerts', icon: BellRing, badgeKey: 'alerts' },
      { tab: 'incidents', label: 'Incidents', icon: Siren },
      { tab: 'ingestion', label: 'Ingestion', icon: FolderInput },
    ],
  },
  {
    id: 'administration',
    label: 'Administration',
    items: [
      { tab: 'users', label: 'Users & Roles', icon: Users },
      { tab: 'audit', label: 'PII audit log', icon: FileLock2 },
      { tab: 'retention', label: 'Data retention', icon: Archive },
      { tab: 'settings', label: 'Settings', icon: Settings },
    ],
  },
]);

/** Tab id for a pathname ("/logs/..." -> "logs"). */
export function tabForPath(pathname) {
  if (!pathname || pathname === '/') return 'dashboard';
  const first = pathname.split('/').filter(Boolean)[0];
  return Object.keys(TAB_PATHS).find((t) => TAB_PATHS[t] === `/${first}`) || null;
}
