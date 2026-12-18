import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within, act } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useSearchParams } from 'react-router-dom';
import App from '../App';
import { logsApi, authApi } from '../api/client';
import { PERSONAS, storeSession } from '../test/utils';

/*
 * Shell-only tests: routing, guards, sidebar, top bar, theme, drawer.
 * Page bodies are replaced by markers so these tests do not depend on page markup.
 */
vi.mock('../api/client', async (importOriginal) => {
  const actual = await importOriginal();
  const ok = (data) => vi.fn().mockResolvedValue({ data });
  return {
    ...actual,
    authApi: { login: ok({}), getMe: vi.fn().mockRejectedValue(new Error('offline')), logout: ok({}), changePassword: ok({}) },
    logsApi: { ...actual.logsApi, getStats: ok({ totalLogs: 5, activeAlerts: 3 }), getLogs: ok({ logs: [], totalItems: 0, totalPages: 1 }), simulateLiveLog: ok({}), getChannels: ok([]) },
    serversApi: { ...actual.serversApi, getServers: ok([]) },
    transactionsApi: { ...actual.transactionsApi, getStats: ok({}) },
  };
});

vi.mock('../pages/OverviewPage', () => ({ default: () => <p>page:overview</p> }));
vi.mock('../pages/TransactionsPage', () => ({ default: () => <p>page:transactions</p> }));
vi.mock('../pages/ServersPage', () => ({ default: () => <p>page:servers</p> }));
vi.mock('../pages/AlertsPage', () => ({ default: () => <p>page:alerts</p> }));
vi.mock('../pages/UsersAdminPage', () => ({ default: () => <p>page:users</p> }));
vi.mock('../pages/IncidentsPage', () => ({ default: () => <p>page:incidents</p> }));
vi.mock('../pages/AuditPage', () => ({ default: () => <p>page:audit</p> }));
vi.mock('../pages/LogsPage', () => ({
  default: function LogsMarker() {
    const [params] = useSearchParams();
    return <p>page:logs search={params.get('search') || ''}</p>;
  },
}));
vi.mock('../components/LoginPage', () => ({
  default: ({ onLoginSuccess, notice }) => (
    <div>
      <p>page:login</p>
      {notice && <p>{notice}</p>}
      <button type="button" onClick={() => {
        storeSession(PERSONAS.operator);
        onLoginSuccess(PERSONAS.operator);
      }}>fake-login</button>
    </div>
  ),
}));
vi.mock('../components/ChangePasswordDialog', () => ({ default: ({ forced }) => <div role="dialog" aria-label="Change password">{forced ? 'forced-change' : 'voluntary-change'}</div> }));
vi.mock('../components/ChatbotDrawer', () => ({ default: ({ isOpen }) => (isOpen ? <div role="dialog" aria-label="Operations assistant">chat-open</div> : null) }));
vi.mock('../components/TransactionModal', () => ({ default: () => null }));

function visit(path, user) {
  if (user) storeSession(user);
  window.history.pushState({}, '', path);
  return render(<App />);
}

const nav = () => screen.getByRole('navigation', { name: 'Primary' });

beforeEach(() => {
  document.documentElement.classList.remove('dark');
  window.history.pushState({}, '', '/');
});

describe('routing & guards', () => {
  it('unauthenticated deep link goes to /login and returns to the page after login', async () => {
    const user = userEvent.setup();
    visit('/logs?search=TX-9');
    expect(await screen.findByText('page:login')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'fake-login' }));
    expect(await screen.findByText('page:logs search=TX-9')).toBeInTheDocument();
    expect(window.location.pathname).toBe('/logs');
  });

  it('a signed-in user visiting /login is sent to the overview', async () => {
    visit('/login', PERSONAS.operator);
    expect(await screen.findByText('page:overview')).toBeInTheDocument();
  });

  it('a page outside the role shows "No access" with a link to the first allowed page', async () => {
    const user = userEvent.setup();
    visit('/users', PERSONAS.support);
    expect(await screen.findByText('No access')).toBeInTheDocument();
    expect(screen.queryByText('page:users')).toBeNull();
    await user.click(screen.getByRole('link', { name: 'Go to Overview' }));
    expect(await screen.findByText('page:overview')).toBeInTheDocument();
  });

  it('unknown paths render the 404 page inside the shell', async () => {
    visit('/does/not/exist', PERSONAS.operator);
    expect(await screen.findByText('Page not found')).toBeInTheDocument();
    expect(nav()).toBeInTheDocument();
  });

  it('a user without LOGS_VIEW sees the no-access page and no telemetry is requested', async () => {
    visit('/', { ...PERSONAS.support, permissions: [] });
    expect(await screen.findByText('No console access')).toBeInTheDocument();
    expect(logsApi.getStats).not.toHaveBeenCalled();
  });

  it('forced password change renders only the mandatory dialog (no navigation, no telemetry)', async () => {
    visit('/', { ...PERSONAS.operator, passwordChangeRequired: true });
    expect(await screen.findByText('forced-change')).toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Primary' })).toBeNull();
    expect(logsApi.getStats).not.toHaveBeenCalled();
  });
});

describe('sidebar', () => {
  it('SUPPORT: monitoring pages + Assistant; no Alerts, no Users', async () => {
    visit('/', PERSONAS.support);
    await screen.findByText('page:overview');
    const n = within(nav());
    for (const name of ['Overview', 'Transactions', 'Logs', 'Servers']) {
      expect(n.getByRole('link', { name })).toBeInTheDocument();
    }
    expect(n.getByRole('button', { name: 'Assistant' })).toBeInTheDocument();
    expect(n.queryByRole('link', { name: /alerts/i })).toBeNull();
    expect(n.queryByRole('link', { name: /users/i })).toBeNull();
    expect(n.queryByRole('link', { name: 'Incidents' })).toBeNull();
    expect(n.queryByRole('link', { name: 'PII audit log' })).toBeNull();
  });

  it('AUDITOR has no Assistant, Alerts or Incidents — but has the PII audit log', async () => {
    visit('/', PERSONAS.auditor);
    await screen.findByText('page:overview');
    expect(within(nav()).queryByRole('button', { name: 'Assistant' })).toBeNull();
    expect(within(nav()).queryByRole('link', { name: /alerts/i })).toBeNull();
    expect(within(nav()).queryByRole('link', { name: 'Incidents' })).toBeNull();
    expect(within(nav()).getByRole('link', { name: 'PII audit log' })).toHaveAttribute('href', '/audit');
  });

  it('AUDITOR can deep-link to /audit but /incidents shows "No access"', async () => {
    const { unmount } = visit('/audit', PERSONAS.auditor);
    expect(await screen.findByText('page:audit')).toBeInTheDocument();
    expect(screen.getByRole('heading', { level: 1, name: 'PII audit log' })).toBeInTheDocument();
    unmount();
    visit('/incidents', PERSONAS.auditor);
    expect(await screen.findByText('No access')).toBeInTheDocument();
    expect(screen.queryByText('page:incidents')).toBeNull();
  });

  it('OPERATOR has Incidents (Operations group) but not the PII audit log', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    expect(within(nav()).queryByRole('link', { name: 'PII audit log' })).toBeNull();
    await user.click(within(nav()).getByRole('link', { name: 'Incidents' }));
    expect(await screen.findByText('page:incidents')).toBeInTheDocument();
    expect(window.location.pathname).toBe('/incidents');
    expect(screen.getByRole('heading', { level: 1, name: 'Incidents' })).toBeInTheDocument();
  });

  it('OPERATOR sees Alerts with the unacknowledged badge; ADMIN sees Users & Roles', async () => {
    const { unmount } = visit('/', PERSONAS.operator);
    expect(await within(nav()).findByLabelText('3 unacknowledged')).toBeInTheDocument();
    expect(within(nav()).queryByRole('link', { name: /users/i })).toBeNull();
    unmount();
    visit('/', PERSONAS.admin);
    expect(await within(nav()).findByRole('link', { name: /users & roles/i })).toBeInTheDocument();
    expect(within(nav()).getByRole('link', { name: 'Incidents' })).toBeInTheDocument();
    expect(within(nav()).getByRole('link', { name: 'PII audit log' })).toBeInTheDocument();
  });

  it('marks the current page and navigates between pages', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    expect(within(nav()).getByRole('link', { name: 'Overview' })).toHaveAttribute('aria-current', 'page');
    await user.click(within(nav()).getByRole('link', { name: 'Transactions' }));
    expect(await screen.findByText('page:transactions')).toBeInTheDocument();
    expect(within(nav()).getByRole('link', { name: 'Transactions' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('heading', { level: 1, name: 'Transactions' })).toBeInTheDocument();
  });

  it('collapse toggle is remembered', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    await user.click(screen.getByRole('button', { name: 'Collapse sidebar' }));
    expect(screen.getByRole('button', { name: 'Expand sidebar' })).toHaveAttribute('aria-pressed', 'true');
    expect(localStorage.getItem('nib_pref_sidebar_collapsed')).toBe('true');
  });

  it('Assistant opens the chatbot drawer', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    await user.click(within(nav()).getByRole('button', { name: 'Assistant' }));
    expect(screen.getByRole('dialog', { name: 'Operations assistant' })).toBeInTheDocument();
  });

  it('account menu: change password and logout', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    await user.click(screen.getByRole('button', { name: /account menu/i }));
    await user.click(screen.getByRole('menuitem', { name: 'Change password' }));
    expect(screen.getByText('voluntary-change')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /account menu/i }));
    await user.click(screen.getByRole('menuitem', { name: 'Log out' }));
    expect(await screen.findByText('page:login')).toBeInTheDocument();
    expect(authApi.logout).toHaveBeenCalled();
    expect(localStorage.getItem('nib_token')).toBeNull();
  });
});

describe('theme', () => {
  it('toggle switches the dark class and remembers the choice', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    await user.click(screen.getByRole('button', { name: 'Switch to dark theme' }));
    expect(document.documentElement).toHaveClass('dark');
    expect(localStorage.getItem('nib_pref_theme')).toBe('dark');
    await user.click(screen.getByRole('button', { name: 'Switch to light theme' }));
    expect(document.documentElement).not.toHaveClass('dark');
  });

  it('a saved dark preference is applied on start', async () => {
    localStorage.setItem('nib_pref_theme', 'dark');
    visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    expect(document.documentElement).toHaveClass('dark');
  });
});

describe('top bar', () => {
  it('global search opens the logs page filtered by the query', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.support);
    await screen.findByText('page:overview');
    await user.type(screen.getByRole('searchbox', { name: /search logs or transaction id/i }), '  TX-NIB-10001 {enter}');
    expect(await screen.findByText('page:logs search=TX-NIB-10001')).toBeInTheDocument();
  });

  it('Simulate live is shown only when permitted and enabled', async () => {
    const { unmount } = visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    expect(screen.getByRole('button', { name: /simulate live/i })).toBeInTheDocument();
    unmount();
    visit('/', PERSONAS.support);
    await screen.findByText('page:overview');
    expect(screen.queryByRole('button', { name: /simulate live/i })).toBeNull();
  });

  it('mobile drawer opens from the menu button and Esc closes it, returning focus', async () => {
    const user = userEvent.setup();
    visit('/', PERSONAS.operator);
    await screen.findByText('page:overview');
    const menu = screen.getByRole('button', { name: 'Open navigation' });
    await user.click(menu);
    const drawer = screen.getByRole('dialog', { name: 'Navigation' });
    expect(within(drawer).getByRole('link', { name: 'Logs' })).toBeInTheDocument();
    await act(async () => {
      await user.keyboard('{Escape}');
    });
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Navigation' })).toBeNull());
    expect(menu).toHaveFocus();
  });
});
