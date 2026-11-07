import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ChangePasswordDialog from './ChangePasswordDialog';
import { authApi } from '../api/client';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  authApi: { changePassword: vi.fn() },
}));

beforeEach(() => { authApi.changePassword.mockReset(); });

const fields = () => ({
  current: screen.getByLabelText(/^current password$/i),
  next: screen.getByLabelText(/^new password$/i),
  confirm: screen.getByLabelText(/confirm new password/i),
  submit: screen.getByRole('button', { name: /update password/i }),
});

const rule = (label) => screen.getByText(label).closest('li');

describe('ChangePasswordDialog — accessibility', () => {
  it('is a labelled modal dialog with focus on the first field', () => {
    render(<ChangePasswordDialog username="emeliya" onCancel={vi.fn()} />);
    const dialog = screen.getByRole('dialog', { name: /^change password$/i });
    expect(dialog).toHaveAttribute('aria-modal', 'true');
    expect(fields().current).toHaveFocus();
  });

  it('voluntary mode: Escape and Cancel close it', async () => {
    const onCancel = vi.fn();
    const user = userEvent.setup();
    render(<ChangePasswordDialog username="emeliya" onCancel={onCancel} />);
    await user.keyboard('{Escape}');
    await user.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(onCancel).toHaveBeenCalledTimes(2);
  });

  it('forced mode: cannot be dismissed, offers Logout instead', async () => {
    const onLogout = vi.fn();
    const user = userEvent.setup();
    render(<ChangePasswordDialog forced username="emeliya" onLogout={onLogout} />);
    const dialog = screen.getByRole('dialog', { name: /password change required/i });
    expect(within(dialog).queryByRole('button', { name: /cancel|close dialog/i })).toBeNull();
    await user.keyboard('{Escape}');
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: /logout/i }));
    expect(onLogout).toHaveBeenCalled();
  });

  it('show/hide toggles all password fields', async () => {
    const user = userEvent.setup();
    render(<ChangePasswordDialog username="emeliya" onCancel={vi.fn()} />);
    expect(fields().next).toHaveAttribute('type', 'password');
    await user.click(screen.getByRole('button', { name: /show passwords/i }));
    expect(fields().next).toHaveAttribute('type', 'text');
    expect(fields().current).toHaveAttribute('type', 'text');
  });
});

describe('ChangePasswordDialog — policy validation', () => {
  it.each([
    ['too short', 'Ab1#short'],
    ['no uppercase', 'lowercase#only1'],
    ['no lowercase', 'UPPERCASE#ONLY1'],
    ['no digit', 'NoDigitsHere#!'],
    ['no symbol', 'NoSymbolsHere12'],
    ['contains the username', 'Emeliya#Passw0rd'],
  ])('%s: submit stays disabled and no API call', async (_name, pw) => {
    const user = userEvent.setup();
    render(<ChangePasswordDialog username="emeliya" onCancel={vi.fn()} />);
    const f = fields();
    await user.type(f.current, 'Current#Pass2026');
    await user.type(f.next, pw);
    await user.type(f.confirm, pw);
    expect(f.submit).toBeDisabled();
    await user.click(f.submit);
    expect(authApi.changePassword).not.toHaveBeenCalled();
  });

  it('checklist reflects each rule live', async () => {
    const user = userEvent.setup();
    render(<ChangePasswordDialog username="emeliya" onCancel={vi.fn()} />);
    await user.type(fields().current, 'Current#Pass2026');
    await user.type(fields().next, 'abc');
    expect(rule('A lowercase letter')).toHaveAttribute('data-ok', 'true');
    expect(rule('An uppercase letter')).toHaveAttribute('data-ok', 'false');
    expect(rule('12–128 characters')).toHaveAttribute('data-ok', 'false');
  });

  it('new password must differ from the current one', async () => {
    const user = userEvent.setup();
    render(<ChangePasswordDialog username="emeliya" onCancel={vi.fn()} />);
    const f = fields();
    await user.type(f.current, 'Same#Passw0rd2026');
    await user.type(f.next, 'Same#Passw0rd2026');
    await user.type(f.confirm, 'Same#Passw0rd2026');
    expect(rule('Differs from the current password')).toHaveAttribute('data-ok', 'false');
    expect(f.submit).toBeDisabled();
  });

  it('confirmation mismatch is flagged and blocks submit', async () => {
    const user = userEvent.setup();
    render(<ChangePasswordDialog username="emeliya" onCancel={vi.fn()} />);
    const f = fields();
    await user.type(f.current, 'Current#Pass2026');
    await user.type(f.next, 'Strong#Passw0rd2026');
    await user.type(f.confirm, 'Strong#Passw0rd2027');
    expect(screen.getByText('Passwords do not match.')).toBeInTheDocument();
    expect(f.submit).toBeDisabled();
  });

  it('valid input submits once and hands the new auth response to the app', async () => {
    const response = { token: 'new', username: 'emeliya', passwordChangeRequired: false };
    authApi.changePassword.mockResolvedValue({ data: response });
    const onChanged = vi.fn();
    const user = userEvent.setup();
    render(<ChangePasswordDialog username="emeliya" onChanged={onChanged} onCancel={vi.fn()} />);
    const f = fields();
    await user.type(f.current, 'Current#Pass2026');
    await user.type(f.next, 'Strong#Passw0rd2026');
    await user.type(f.confirm, 'Strong#Passw0rd2026');
    expect(f.submit).toBeEnabled();
    await user.click(f.submit);
    expect(authApi.changePassword).toHaveBeenCalledWith('Current#Pass2026', 'Strong#Passw0rd2026');
    expect(onChanged).toHaveBeenCalledWith(response);
  });

  it('backend rejection (wrong current password) is shown in the dialog', async () => {
    authApi.changePassword.mockImplementation(async () => {
      throw { response: { status: 400, data: { code: 'VALIDATION_FAILED', message: 'Current password is incorrect' } } };
    });
    const onChanged = vi.fn();
    const user = userEvent.setup();
    render(<ChangePasswordDialog username="emeliya" onChanged={onChanged} onCancel={vi.fn()} />);
    const f = fields();
    await user.type(f.current, 'Wrong#Pass2026x');
    await user.type(f.next, 'Strong#Passw0rd2026');
    await user.type(f.confirm, 'Strong#Passw0rd2026');
    await user.click(f.submit);
    expect(await screen.findByRole('alert')).toHaveTextContent('Current password is incorrect');
    expect(onChanged).not.toHaveBeenCalled();
  });
});
