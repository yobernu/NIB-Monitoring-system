/**
 * UI preferences persisted in the browser. Only these two non-sensitive keys may ever be stored here;
 * session data lives in auth/session.js, and customer data is never persisted.
 */
export const PREFERENCE_KEYS = Object.freeze({
  theme: 'nib_pref_theme',
  sidebarCollapsed: 'nib_pref_sidebar_collapsed',
});

const THEMES = ['light', 'dark', 'system'];

function storage() {
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

function read(key) {
  try {
    return storage()?.getItem(key) ?? null;
  } catch {
    return null;
  }
}

function write(key, value) {
  try {
    storage()?.setItem(key, value);
  } catch {
    // storage unavailable (private mode / blocked) — preference simply isn't remembered
  }
}

/** @returns {'light'|'dark'|'system'} */
export function getThemePreference() {
  const value = read(PREFERENCE_KEYS.theme);
  return THEMES.includes(value) ? value : 'system';
}

export function setThemePreference(theme) {
  if (THEMES.includes(theme)) write(PREFERENCE_KEYS.theme, theme);
}

export function getSidebarCollapsed() {
  return read(PREFERENCE_KEYS.sidebarCollapsed) === 'true';
}

export function setSidebarCollapsed(collapsed) {
  write(PREFERENCE_KEYS.sidebarCollapsed, collapsed ? 'true' : 'false');
}
