/** Permission and role names issued by the backend (see DataInitializer / RAD §2). */
export const PERMISSIONS = Object.freeze({
  LOGS_VIEW: 'LOGS_VIEW',
  LOGS_EXPORT: 'LOGS_EXPORT',
  SERVERS_MANAGE: 'SERVERS_MANAGE',
  PII_DECRYPT: 'PII_DECRYPT',
  ALERTS_MANAGE: 'ALERTS_MANAGE',
  CHAT_ACCESS: 'CHAT_ACCESS',
});

export const ROLES = Object.freeze({
  ADMIN: 'ROLE_ADMIN',
});

const names = (list) =>
  (Array.isArray(list) ? list : [])
    .map((item) => (typeof item === 'string' ? item : item?.name))
    .filter(Boolean);

export function hasPermission(user, permission) {
  if (!user || !permission) return false;
  return names(user.permissions).includes(permission);
}

export function hasRole(user, role) {
  if (!user || !role) return false;
  return names(user.roles).includes(role);
}

export function isAdmin(user) {
  return hasRole(user, ROLES.ADMIN);
}

/** Navigation tabs the user may open, in display order. The UI never renders a tab outside this list. */
export function visibleTabs(user) {
  const tabs = [];
  if (hasPermission(user, PERMISSIONS.LOGS_VIEW)) {
    tabs.push('dashboard', 'transactions', 'servers', 'logs');
  }
  if (isAdmin(user)) tabs.push('users');
  if (hasPermission(user, PERMISSIONS.ALERTS_MANAGE)) tabs.push('alerts', 'incidents');
  if (hasPermission(user, PERMISSIONS.SERVERS_MANAGE)) tabs.push('ingestion');
  if (hasPermission(user, PERMISSIONS.PII_DECRYPT)) tabs.push('audit');
  if (isAdmin(user)) tabs.push('retention', 'settings');
  return tabs;
}

export function canSimulate(user) {
  return hasPermission(user, PERMISSIONS.SERVERS_MANAGE) && user?.features?.simulationEnabled === true;
}
