import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, act, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import App, { SESSION_EXPIRED_NOTICE } from './App';
import { logsApi, authApi, SESSION_EXPIRED_EVENT, PASSWORD_CHANGE_REQUIRED_EVENT } from './api/client';
import { PERSONAS, storeSession } from './test/utils';

/**
 * Full-app integration (real pages, mocked HTTP): authentication gate, session lifecycle,
 * RBAC-driven UI across pages, and the Logs filter -> API param wiring (FR-3.1 / FR-3.3).
 */
vi.mock('./api/client', async (importOriginal) => {
  const ok = (data) => vi.fn().mockResolvedValue({ data });
  const series = { range: '24h', bucket: 'HOUR', points: [] };
  return {
    ...(await importOriginal()),
    logsApi: {
      getLogs: ok({
        logs: [{ id: 1, timestamp: '2026-10-01T10:15:30', logLevel: 'INFO', serverName: 'nib-superapp-srv01', serviceName: 'Svc',
          transactionId: 'TX-1', accountNumber: '7000****5678', phoneNumber: '+2519****3344', message: 'Customer transfer', isOnline: true }],
        currentPage: 0, totalPages: 1, totalItems: 1,
      }),
      getStats: ok({ totalLogs: 1, activeAlerts: 3 }),
      getChannels: ok(['SUPERAPP', 'USSD']),
      getTimeseries: ok(series),
      simulateLiveLog: ok({}),
      uploadLogFile: ok({}),
      unmask: ok({}),
    },
    serversApi: {
      getServers: ok([
        { name: 'nib-superapp-srv01', status: 'ONLINE', logFormat: 'PIPE_DELIMITED', totalLogCount: 1, errorLogCount: 0 },
        { name: 'nib-wso2-esb01', status: 'ONLINE', logFormat: 'XML_BRACKETED', totalLogCount: 0, errorLogCount: 0 },
      ]),
      updateStatus: ok({}),
    },
    alertsApi: { getAlerts: ok({ alerts: [], totalItems: 0, totalPages: 1 }), acknowledge: ok({}), dispatchEmail: ok({}) },
    transactionsApi: { getStats: ok({}), getTimeseries: ok(series), getTransactions: ok({ transactions: [] }), getTrace: ok({}), getCorrelatedLogs: ok([]) },
    usersApi: { getUsers: ok([]), resetPassword: ok({}) },
    rolesApi: { getRoles: ok([]), getPermissions: ok([]) },
    incidentsApi: {
      createIncident: ok({}),
      getIncidents: ok({ incidents: [{ id: 5, title: 'ESB mediation faults', severity: 'HIGH', status: 'OPEN', serverName: 'nib-wso2-esb01' }], currentPage: 0, totalItems: 1, totalPages: 1 }),
      getSummary: ok({ open: 1, investigating: 0, resolved: 0, closed: 0, critical: 0, high: 1 }),
      getIncident: ok({ incident: { id: 5, title: 'ESB mediation faults', severity: 'HIGH', status: 'OPEN' }, relatedLogs: [] }),
      getAssignees: ok([]),
    },
    auditApi: {
      getPiiAudit: ok({ auditLogs: [{ id: 1, operatorUsername: 'hilwa', action: 'UNMASK_CUSTOMER_PII', recordId: 1, justification: 'Dispute ticket CR-1', timestamp: '2026-11-07T09:00:00' }], currentPage: 0, totalItems: 1, totalPages: 1 }),
    },
    chatApi: { query: ok({ reply: '' }) },
    authApi: { login: vi.fn(), getMe: ok({}), changePassword: vi.fn(), logout: vi.fn().mockResolvedValue({}) },
  };
});

const lastLogParams = () => logsApi.getLogs.mock.calls.at(-1)[0];
const sidebar = () => screen.getByRole('navigation', { name: 'Primary' });
const navLink = (name) => within(sidebar()).queryByRole('link', { name: new RegExp(`^${name}`, 'i') });

function visit(path = '/', persona) {
  if (persona) storeSession(persona);
  window.history.pushState({}, '', path);
  return render(<App />);
}

async function signIn(user, username = 'emeliya', password = 'whatever') {
  await user.type(screen.getByPlaceholderText('Enter staff username'), username);
  await user.type(screen.getByPlaceholderText('Enter password'), password);
  await user.click(screen.getByRole('button', { name: /sign in to telemetry console/i }));
}

async function openAccountMenu(user) {
  await user.click(screen.getByRole('button', { name: /account menu/i }));
}

beforeEach(() => {
  window.history.pushState({}, '', '/');
  document.documentElement.classList.remove('dark');
  authApi.getMe.mockReset().mockResolvedValue({ data: {} });
  authApi.login.mockReset();
  authApi.changePassword.mockReset();
});

describe('App — authentication gate', () => {
  it('shows the login page when no session exists', () => {
    visit('/');
    expect(screen.getByRole('button', { name: /sign in/i })).toBeInTheDocument();
    expect(logsApi.getLogs).not.toHaveBeenCalled();
  });

  it('a corrupted stored session falls back to the login page', () => {
    localStorage.setItem('nib_token', 't');
    localStorage.setItem('nib_user', '{not json');
    expect(() => visit('/')).not.toThrow();
    expect(screen.getByRole('button', { name: /sign in/i })).toBeInTheDocument();
  });

  it('a profile without a token is not treated as a session', () => {
    localStorage.setItem('nib_user', JSON.stringify(PERSONAS.admin));
    visit('/');
    expect(screen.getByRole('button', { name: /sign in/i })).toBeInTheDocument();
  });
});

describe('App — Logs page filter -> API params', () => {
  beforeEach(() => {
    logsApi.getLogs.mockClear();
  });

  const openLogs = async () => {
    visit('/logs', PERSONAS.operator);
    await screen.findByText('Customer transfer');
  };

  it('initial load asks for page 0 / size 20 with no filters', async () => {
    await openLogs();
    expect(logsApi.getLogs).toHaveBeenCalledWith({ page: 0, size: 20 });
  });

  it('mode Online -> isOnline=true, History -> isOnline=false, All -> no isOnline', async () => {
    const user = userEvent.setup();
    await openLogs();
    await user.click(screen.getByRole('radio', { name: 'Online' }));
    await waitFor(() => expect(lastLogParams()).toMatchObject({ page: 0, isOnline: true }));
    await user.click(screen.getByRole('radio', { name: 'History' }));
    await waitFor(() => expect(lastLogParams()).toMatchObject({ page: 0, isOnline: false }));
    await user.click(screen.getByRole('radio', { name: 'All' }));
    await waitFor(() => expect(lastLogParams()).not.toHaveProperty('isOnline'));
  });

  it('Business transactions only -> businessOnly=true, and off removes it', async () => {
    const user = userEvent.setup();
    await openLogs();
    const toggle = screen.getByRole('switch', { name: /business transactions only/i });
    await user.click(toggle);
    await waitFor(() => expect(lastLogParams()).toMatchObject({ businessOnly: true }));
    await user.click(toggle);
    await waitFor(() => expect(lastLogParams()).not.toHaveProperty('businessOnly'));
  });

  it('server + level filters are forwarded; ALL is never sent', async () => {
    const user = userEvent.setup();
    await openLogs();
    await user.selectOptions(screen.getByRole('combobox', { name: 'Server' }), 'nib-wso2-esb01');
    await user.selectOptions(screen.getByRole('combobox', { name: 'Level' }), 'ERROR');
    await waitFor(() => expect(lastLogParams()).toMatchObject({ serverName: 'nib-wso2-esb01', logLevel: 'ERROR', page: 0 }));
    expect(Object.values(lastLogParams())).not.toContain('ALL');
  });

  it('logout revokes the token server-side, clears the session and returns to login', async () => {
    const user = userEvent.setup();
    await openLogs();
    await openAccountMenu(user);
    await user.click(screen.getByRole('menuitem', { name: 'Log out' }));
    expect(authApi.logout).toHaveBeenCalledWith('test.jwt.token');
    expect(localStorage.getItem('nib_token')).toBeNull();
    expect(localStorage.getItem('nib_user')).toBeNull();
    expect(await screen.findByRole('button', { name: /sign in/i })).toBeInTheDocument();
    expect(screen.queryByText(SESSION_EXPIRED_NOTICE)).toBeNull(); // voluntary logout is not "expired"
  });
});

describe('App — permission-based UI (least privilege)', () => {
  /** Overview (upload), top bar (simulate), sidebar (alerts/users/assistant), then Logs (unmask/export). */
  async function inspect(persona) {
    const view = visit('/', persona);
    await screen.findByText('Customer transfer');
    const overview = {
      upload: screen.queryByRole('button', { name: /^upload log$/i }) !== null,
      simulate: screen.queryByRole('button', { name: /simulate live/i }) !== null,
      alerts: navLink('alerts') !== null,
      users: navLink('users') !== null,
      assistant: within(sidebar()).queryByRole('button', { name: 'Assistant' }) !== null,
    };
    view.unmount();
    visit('/logs', persona);
    await screen.findByText('Customer transfer');
    return {
      ...overview,
      unmask: screen.queryAllByRole('button', { name: /unmask customer pii/i }).length > 0,
      export: screen.queryByRole('button', { name: /export csv/i }) !== null,
    };
  }

  it('SUPPORT: no Users/Alerts, no upload, unmask, export or simulate — but has the assistant', async () => {
    expect(await inspect(PERSONAS.support)).toEqual({
      upload: false, simulate: false, alerts: false, users: false, assistant: true, unmask: false, export: false,
    });
  });

  it('OPERATOR: Alerts (with badge), upload, export, simulate, assistant — no Users and no unmask', async () => {
    expect(await inspect(PERSONAS.operator)).toEqual({
      upload: true, simulate: true, alerts: true, users: false, assistant: true, unmask: false, export: true,
    });
    expect(within(sidebar()).getByLabelText('3 unacknowledged')).toBeInTheDocument();
  });

  it('AUDITOR: can unmask — no assistant, alerts, upload, export or simulate', async () => {
    expect(await inspect(PERSONAS.auditor)).toEqual({
      upload: false, simulate: false, alerts: false, users: false, assistant: false, unmask: true, export: false,
    });
  });

  it('ADMIN sees Users & Roles and can open it', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.admin);
    await screen.findByText('Customer transfer');
    await user.click(navLink('users & roles'));
    expect(await screen.findByRole('button', { name: /add staff account/i })).toBeInTheDocument();
    expect(window.location.pathname).toBe('/users');
  });

  it('OPERATOR reaches Incidents from the sidebar; it lists incidents and is not offered the PII audit log', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.operator);
    await screen.findByText('Customer transfer');
    expect(navLink('pii audit log')).toBeNull();
    await user.click(navLink('incidents'));
    expect(await screen.findByText('ESB mediation faults')).toBeInTheDocument();
    expect(window.location.pathname).toBe('/incidents');
  });

  it('AUDITOR reaches the PII audit log; incidents are not available', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.auditor);
    await screen.findByText('Customer transfer');
    expect(navLink('incidents')).toBeNull();
    await user.click(navLink('pii audit log'));
    expect(await screen.findByText('Dispute ticket CR-1')).toBeInTheDocument();
    expect(window.location.pathname).toBe('/audit');
  });

  it('Simulate is hidden when the server disables simulation, even for operators', async () => {
    visit('/', { ...PERSONAS.operator, features: { simulationEnabled: false } });
    await screen.findByText('Customer transfer');
    expect(screen.queryByRole('button', { name: /simulate live/i })).toBeNull();
  });

  it('a user without LOGS_VIEW gets a no-access screen and no telemetry is requested', async () => {
    logsApi.getLogs.mockClear();
    visit('/', { ...PERSONAS.support, roles: ['ROLE_CUSTOM'], permissions: [] });
    expect(await screen.findByText(/no console access/i)).toBeInTheDocument();
    expect(logsApi.getLogs).not.toHaveBeenCalled();
  });

  it('a deep link to a forbidden page shows "No access" (UAT N-2) and loads nothing of it', async () => {
    visit('/users', PERSONAS.support);
    expect(await screen.findByText('No access')).toBeInTheDocument();
    expect(screen.getByText(/does not include access to Users & Roles/)).toBeInTheDocument();
    expect(window.location.pathname).toBe('/users');
    expect(screen.getByRole('link', { name: 'Go to Overview' })).toHaveAttribute('href', '/');
  });

  it('/auth/me revalidation refreshes permissions (e.g. role revoked server-side)', async () => {
    authApi.getMe.mockResolvedValue({ data: { ...PERSONAS.operator, permissions: ['LOGS_VIEW'] } });
    visit('/', PERSONAS.operator);
    await screen.findByText('Customer transfer');
    await waitFor(() => expect(navLink('alerts')).toBeNull());
    expect(JSON.parse(localStorage.getItem('nib_user')).permissions).toEqual(['LOGS_VIEW']);
    expect(localStorage.getItem('nib_token')).toBe('test.jwt.token'); // token kept
  });

  it('/auth/me for a different user is ignored', async () => {
    authApi.getMe.mockResolvedValue({ data: { ...PERSONAS.admin } });
    visit('/', PERSONAS.support);
    await screen.findByText('Customer transfer');
    await waitFor(() => expect(authApi.getMe).toHaveBeenCalled());
    expect(navLink('users')).toBeNull();
  });
});

describe('App — session expiry', () => {
  it('a 401 anywhere (session-expired event) returns to login with a notice and wipes telemetry', async () => {
    visit('/', PERSONAS.operator);
    await screen.findByText('Customer transfer');

    act(() => {
      localStorage.clear(); // the interceptor clears storage before dispatching
      window.dispatchEvent(new CustomEvent(SESSION_EXPIRED_EVENT));
    });

    expect(await screen.findByText(SESSION_EXPIRED_NOTICE)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /sign in/i })).toBeInTheDocument();
    expect(screen.queryByText('Customer transfer')).toBeNull();
  });

  it('the notice disappears after a successful re-login and the user returns to the same page', async () => {
    authApi.login.mockResolvedValue({ data: { ...PERSONAS.operator, token: 'fresh' } });
    const user = userEvent.setup();
    visit('/logs', PERSONAS.operator);
    await screen.findByText('Customer transfer');
    act(() => { window.dispatchEvent(new CustomEvent(SESSION_EXPIRED_EVENT)); });
    await screen.findByText(SESSION_EXPIRED_NOTICE);

    await signIn(user);
    expect(await screen.findByText('Customer transfer')).toBeInTheDocument();
    expect(screen.queryByText(SESSION_EXPIRED_NOTICE)).toBeNull();
    expect(window.location.pathname).toBe('/logs');
  });
});

describe('App — forced password change', () => {
  const fillDialog = async (user, dialog, { current, next, confirm = next }) => {
    await user.type(within(dialog).getByLabelText(/^current password$/i), current);
    await user.type(within(dialog).getByLabelText(/^new password$/i), next);
    await user.type(within(dialog).getByLabelText(/confirm new password/i), confirm);
  };

  it('login with passwordChangeRequired -> mandatory dialog -> PUT /auth/password -> overview with new token', async () => {
    logsApi.getLogs.mockClear();
    authApi.login.mockResolvedValue({ data: { ...PERSONAS.operator, token: 'temp-token', passwordChangeRequired: true } });
    authApi.changePassword.mockResolvedValue({ data: { ...PERSONAS.operator, token: 'new-token', passwordChangeRequired: false } });
    const user = userEvent.setup();
    visit('/');

    await signIn(user, 'emeliya', 'Temp#Pass2026');

    const dialog = await screen.findByRole('dialog', { name: /password change required/i });
    expect(within(dialog).queryByRole('button', { name: /cancel|close dialog/i })).toBeNull();
    await user.keyboard('{Escape}');
    expect(screen.getByRole('dialog', { name: /password change required/i })).toBeInTheDocument();
    expect(logsApi.getLogs).not.toHaveBeenCalled(); // no telemetry before the change

    await fillDialog(user, dialog, { current: 'Temp#Pass2026', next: 'Strong#Passw0rd2026' });
    await user.click(within(dialog).getByRole('button', { name: /update password/i }));

    expect(authApi.changePassword).toHaveBeenCalledWith('Temp#Pass2026', 'Strong#Passw0rd2026');
    expect(await screen.findByText('Customer transfer')).toBeInTheDocument();
    expect(localStorage.getItem('nib_token')).toBe('new-token');
    expect(JSON.parse(localStorage.getItem('nib_user')).passwordChangeRequired).toBe(false);
    expect(screen.getByText('Password updated successfully.')).toBeInTheDocument();
  });

  it('a 403 PASSWORD_CHANGE_REQUIRED from any API forces the dialog', async () => {
    visit('/', PERSONAS.operator);
    await screen.findByText('Customer transfer');
    act(() => { window.dispatchEvent(new CustomEvent(PASSWORD_CHANGE_REQUIRED_EVENT)); });
    expect(await screen.findByRole('dialog', { name: /password change required/i })).toBeInTheDocument();
    expect(screen.queryByText('Customer transfer')).toBeNull();
  });

  it('the forced dialog offers logout', async () => {
    const user = userEvent.setup();
    visit('/', { ...PERSONAS.operator, passwordChangeRequired: true });
    const dialog = await screen.findByRole('dialog', { name: /password change required/i });
    await user.click(within(dialog).getByRole('button', { name: /log ?out/i }));
    expect(await screen.findByRole('button', { name: /sign in/i })).toBeInTheDocument();
    expect(localStorage.getItem('nib_token')).toBeNull();
  });

  it('voluntary change from the account menu can be cancelled with Escape', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.support);
    await screen.findByText('Customer transfer');
    await openAccountMenu(user);
    await user.click(screen.getByRole('menuitem', { name: 'Change password' }));
    expect(screen.getByRole('dialog', { name: /^change password$/i })).toBeInTheDocument();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).toBeNull();
  });
});
