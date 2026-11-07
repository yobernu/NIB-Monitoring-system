/**
 * Client-side mirror of the backend password policy, for instant feedback only.
 * The backend remains authoritative.
 */
export const PASSWORD_MIN_LENGTH = 12;
export const PASSWORD_MAX_LENGTH = 128;

export function evaluatePassword(password, { username = '', currentPassword } = {}) {
  const pw = typeof password === 'string' ? password : '';
  const user = (username || '').trim().toLowerCase();

  const rules = [
    { id: 'length', label: `${PASSWORD_MIN_LENGTH}–${PASSWORD_MAX_LENGTH} characters`, ok: pw.length >= PASSWORD_MIN_LENGTH && pw.length <= PASSWORD_MAX_LENGTH },
    { id: 'upper', label: 'An uppercase letter', ok: /[A-Z]/.test(pw) },
    { id: 'lower', label: 'A lowercase letter', ok: /[a-z]/.test(pw) },
    { id: 'digit', label: 'A digit', ok: /[0-9]/.test(pw) },
    { id: 'symbol', label: 'A symbol', ok: /[^A-Za-z0-9]/.test(pw) },
    { id: 'username', label: 'Does not contain the username', ok: !user || !pw.toLowerCase().includes(user) },
  ];
  if (currentPassword !== undefined) {
    rules.push({ id: 'different', label: 'Differs from the current password', ok: pw.length > 0 && pw !== currentPassword });
  }
  return rules;
}

export function isPasswordValid(password, options) {
  return evaluatePassword(password, options).every((r) => r.ok);
}

export const USERNAME_PATTERN = /^[A-Za-z0-9._-]{3,50}$/;
