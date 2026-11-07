/**
 * Browser session storage for the staff JWT and the (non-sensitive) staff profile.
 * Customer PII and passwords must never be written here.
 */
const TOKEN_KEY = 'nib_token';
const USER_KEY = 'nib_user';

// Only these profile fields are persisted (no token, no credentials)
const PROFILE_FIELDS = ['username', 'fullName', 'email', 'roles', 'permissions', 'passwordChangeRequired', 'features'];

function safeStorage() {
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

export function toProfile(authResponse) {
  if (!authResponse || typeof authResponse !== 'object') return null;
  const profile = {};
  for (const field of PROFILE_FIELDS) {
    if (authResponse[field] !== undefined) profile[field] = authResponse[field];
  }
  profile.roles = Array.isArray(profile.roles) ? profile.roles : [];
  profile.permissions = Array.isArray(profile.permissions) ? profile.permissions : [];
  profile.passwordChangeRequired = profile.passwordChangeRequired === true;
  profile.features = profile.features && typeof profile.features === 'object' ? profile.features : {};
  return profile;
}

export function getToken() {
  return safeStorage()?.getItem(TOKEN_KEY) || null;
}

export function getStoredUser() {
  const storage = safeStorage();
  if (!storage || !storage.getItem(TOKEN_KEY)) return null;
  try {
    const raw = storage.getItem(USER_KEY);
    const parsed = raw ? JSON.parse(raw) : null;
    return parsed && typeof parsed.username === 'string' ? toProfile(parsed) : null;
  } catch {
    return null;
  }
}

/** Persists a session from an AuthResponse; keeps the existing token when the response carries none (e.g. /auth/me). */
export function saveSession(authResponse) {
  const storage = safeStorage();
  const profile = toProfile(authResponse);
  if (!storage || !profile) return profile;
  if (authResponse.token) {
    storage.setItem(TOKEN_KEY, authResponse.token);
  }
  storage.setItem(USER_KEY, JSON.stringify(profile));
  return profile;
}

export function clearSession() {
  const storage = safeStorage();
  if (!storage) return;
  storage.removeItem(TOKEN_KEY);
  storage.removeItem(USER_KEY);
}
