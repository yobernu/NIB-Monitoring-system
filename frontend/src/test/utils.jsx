import { render } from '@testing-library/react';
import { ToastProvider } from '../components/Toast';
import { AuthProvider } from '../auth/AuthContext';

const ALL = ['LOGS_VIEW', 'LOGS_EXPORT', 'SERVERS_MANAGE', 'PII_DECRYPT', 'ALERTS_MANAGE', 'CHAT_ACCESS'];

/** Seeded personas with the exact permission sets from DataInitializer / RAD §2. */
export const PERSONAS = Object.freeze({
  admin: {
    username: 'admin', fullName: 'Nib Administrator', roles: ['ROLE_ADMIN'], permissions: ALL,
    passwordChangeRequired: false, features: { simulationEnabled: true },
  },
  operator: {
    username: 'emeliya', fullName: 'Emeliya Abraham', roles: ['ROLE_OPERATOR'],
    permissions: ['LOGS_VIEW', 'LOGS_EXPORT', 'SERVERS_MANAGE', 'ALERTS_MANAGE', 'CHAT_ACCESS'],
    passwordChangeRequired: false, features: { simulationEnabled: true },
  },
  auditor: {
    username: 'hilwa', fullName: 'Hilwa Bahru', roles: ['ROLE_AUDITOR'], permissions: ['LOGS_VIEW', 'PII_DECRYPT'],
    passwordChangeRequired: false, features: { simulationEnabled: true },
  },
  support: {
    username: 'taye', fullName: 'Taye', roles: ['ROLE_SUPPORT'], permissions: ['LOGS_VIEW', 'CHAT_ACCESS'],
    passwordChangeRequired: false, features: { simulationEnabled: true },
  },
});

/** Renders `ui` inside the toast + auth providers used by the real app shell. */
export function renderWithProviders(ui, { user = PERSONAS.admin } = {}) {
  return render(
    <ToastProvider>
      <AuthProvider user={user}>{ui}</AuthProvider>
    </ToastProvider>
  );
}

/** Stores a session exactly like LoginPage does after a successful login. */
export function storeSession(user, token = 'test.jwt.token') {
  localStorage.setItem('nib_token', token);
  localStorage.setItem('nib_user', JSON.stringify(user));
}
