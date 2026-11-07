import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import LoginPage from './LoginPage';
import { authApi } from '../api/client';
import loginSource from './LoginPage.jsx?raw';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  authApi: { login: vi.fn() },
}));

const fill = async (user, username, password) => {
  if (username !== null) await user.type(screen.getByPlaceholderText('Enter staff username'), username);
  if (password !== null) await user.type(screen.getByPlaceholderText('Enter password'), password);
  await user.click(screen.getByRole('button', { name: /sign in to telemetry console/i }));
};

const rejectWith = (status, data) => () => {
  throw { response: { status, data } };
};

const authResponse = {
  token: 'jwt.token.value', tokenType: 'Bearer', username: 'emeliya', fullName: 'Emeliya Abraham',
  email: 'emeliya@nibbank.et', roles: ['ROLE_OPERATOR'], permissions: ['LOGS_VIEW'],
  passwordChangeRequired: false, features: { simulationEnabled: false },
};

describe('LoginPage (JWT login)', () => {
  beforeEach(() => { authApi.login.mockReset(); });

  it('logs in, stores token + profile and notifies the app', async () => {
    authApi.login.mockResolvedValue({ data: authResponse });
    const onLoginSuccess = vi.fn();
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={onLoginSuccess} />);

    await fill(user, '  emeliya  ', 'NibOperator2026!');

    await waitFor(() => expect(onLoginSuccess).toHaveBeenCalledTimes(1));
    const profile = onLoginSuccess.mock.calls[0][0];
    expect(profile).toMatchObject({ username: 'emeliya', roles: ['ROLE_OPERATOR'], permissions: ['LOGS_VIEW'] });
    expect(profile).not.toHaveProperty('token');
    expect(authApi.login).toHaveBeenCalledWith('emeliya', 'NibOperator2026!'); // username trimmed
    expect(localStorage.getItem('nib_token')).toBe('jwt.token.value');
    const stored = JSON.parse(localStorage.getItem('nib_user'));
    expect(stored.username).toBe('emeliya');
    expect(stored).not.toHaveProperty('token'); // token lives in exactly one place
  });

  it('empty fields are blocked by required-field validation without calling the API', async () => {
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    expect(screen.getByPlaceholderText('Enter staff username')).toBeRequired();
    expect(screen.getByPlaceholderText('Enter password')).toBeRequired();
    await fill(user, null, null);
    expect(authApi.login).not.toHaveBeenCalled();
  });

  it('whitespace-only username is treated as empty and explained', async () => {
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    await fill(user, '   ', 'x');
    expect(authApi.login).not.toHaveBeenCalled();
    expect(await screen.findByText(/provide both username and password/i)).toBeInTheDocument();
  });

  it('shows the server error, clears the password and stores nothing on failure', async () => {
    authApi.login.mockImplementation(rejectWith(401, { message: 'Bad credentials' }));
    const onLoginSuccess = vi.fn();
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={onLoginSuccess} />);
    await fill(user, 'emeliya', 'wrong');

    expect(await screen.findByText('Bad credentials')).toBeInTheDocument();
    expect(onLoginSuccess).not.toHaveBeenCalled();
    expect(localStorage.getItem('nib_token')).toBeNull();
    expect(localStorage.getItem('nib_user')).toBeNull();
    expect(screen.getByPlaceholderText('Enter password')).toHaveValue('');
  });

  it('401 without a server message shows a generic, non-enumerating message', async () => {
    authApi.login.mockImplementation(rejectWith(401, {}));
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    await fill(user, 'no-such-user', 'x');
    expect(await screen.findByText('Invalid username or password')).toBeInTheDocument();
  });

  it('429 lockout message is shown', async () => {
    authApi.login.mockImplementation(rejectWith(429, { code: 'TOO_MANY_REQUESTS', message: 'Too many failed login attempts. Try again later.' }));
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    await fill(user, 'emeliya', 'x');
    expect(await screen.findByText('Too many failed login attempts. Try again later.')).toBeInTheDocument();
  });

  it('429 without body still explains the lockout', async () => {
    authApi.login.mockImplementation(rejectWith(429, undefined));
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    await fill(user, 'emeliya', 'x');
    expect(await screen.findByText(/too many failed login attempts/i)).toBeInTheDocument();
  });

  it('falls back to a generic message when the server is unreachable (network error)', async () => {
    authApi.login.mockImplementation(async () => { throw new Error('Network Error'); });
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    await fill(user, 'emeliya', 'x');
    expect(await screen.findByText(/unable to reach the authentication service/i)).toBeInTheDocument();
  });

  it('shows a session notice (e.g. expired session) passed by the app', () => {
    render(<LoginPage onLoginSuccess={vi.fn()} notice="Your session has expired. Please sign in again." />);
    expect(screen.getByRole('status')).toHaveTextContent('Your session has expired. Please sign in again.');
  });

  it('disables the submit button while authenticating (no double submit)', async () => {
    let resolve;
    authApi.login.mockReturnValue(new Promise((r) => { resolve = r; }));
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    await fill(user, 'emeliya', 'x');

    const busy = await screen.findByRole('button', { name: /authenticating/i });
    expect(busy).toBeDisabled();
    await user.click(busy);
    expect(authApi.login).toHaveBeenCalledTimes(1);
    resolve({ data: authResponse });
  });

  it('password field is masked by default and the toggle is labelled', async () => {
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    const pw = screen.getByLabelText('Password');
    expect(pw).toHaveAttribute('type', 'password');
    await user.click(screen.getByRole('button', { name: 'Show password' }));
    expect(pw).toHaveAttribute('type', 'text');
  });

  it('security: the password is never persisted to browser storage', async () => {
    authApi.login.mockResolvedValue({ data: authResponse });
    const user = userEvent.setup();
    render(<LoginPage onLoginSuccess={vi.fn()} />);
    await fill(user, 'emeliya', 'NibOperator2026!');
    await waitFor(() => expect(localStorage.getItem('nib_token')).not.toBeNull());
    const everything = Object.keys(localStorage).map((k) => localStorage.getItem(k)).join('|');
    expect(everything).not.toContain('NibOperator2026!');
  });

  it('security: production login page does not ship staff credentials (in DOM or JS bundle)', () => {
    const { container } = render(<LoginPage onLoginSuccess={vi.fn()} />);
    const secrets = /NibAdmin2026!|NibOperator2026!|NibAuditor2026!|NibSupport2026!/;
    expect(container.innerHTML).not.toMatch(secrets);
    // Quick-fill handlers embed passwords in the shipped JavaScript even if not visible in the DOM
    expect(loginSource).not.toMatch(secrets);
  });
});
