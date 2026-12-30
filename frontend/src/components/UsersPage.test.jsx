import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import UsersPage from './UsersPage';
import { usersApi, rolesApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  usersApi: {
    getUsers: vi.fn(), createUser: vi.fn(), toggleStatus: vi.fn(), updateRoles: vi.fn(), resetPassword: vi.fn(),
    updateUser: vi.fn(), deleteUser: vi.fn(), unlockUser: vi.fn(), clearLockouts: vi.fn(),
  },
  rolesApi: { getRoles: vi.fn(), getPermissions: vi.fn(), createRole: vi.fn(), updateRole: vi.fn(), deleteRole: vi.fn() },
}));

// Users page is admin-only; the signed-in admin is 'admin' unless a test says otherwise
const render = (ui, persona = PERSONAS.admin) => renderWithProviders(ui, { user: persona });

const users = [
  { id: 1, username: 'tiruwork', fullName: 'Tiruwork', email: 'tiruwork@nibbank.et', department: 'Executive Security & IT', enabled: true, roles: ['ROLE_ADMIN'] },
  { id: 3, username: 'hilwa', fullName: 'Hilwa Bahru', email: 'hilwa@nibbank.et', department: 'Risk & Compliance Audit', enabled: false, roles: ['ROLE_AUDITOR'] },
];
const roles = ['ROLE_ADMIN', 'ROLE_OPERATOR', 'ROLE_AUDITOR', 'ROLE_SUPPORT'].map((name) => ({ name, description: name, permissions: [] }));

beforeEach(() => {
  usersApi.getUsers.mockReset().mockResolvedValue({ data: users });
  usersApi.createUser.mockReset().mockResolvedValue({ data: {} });
  usersApi.toggleStatus.mockReset().mockResolvedValue({ data: {} });
  usersApi.updateRoles.mockReset().mockResolvedValue({ data: {} });
  usersApi.resetPassword.mockReset().mockResolvedValue({ data: {} });
  usersApi.unlockUser.mockReset().mockResolvedValue({ data: {} });
  usersApi.clearLockouts.mockReset().mockResolvedValue({ data: { cleared: 0 } });
  rolesApi.getRoles.mockReset().mockResolvedValue({ data: roles });
  rolesApi.getPermissions.mockReset().mockResolvedValue({ data: [
    { name: 'LOGS_VIEW', description: 'View logs' }, { name: 'LOGS_EXPORT', description: 'Export logs' },
    { name: 'SERVERS_MANAGE', description: 'Manage nodes' }, { name: 'PII_DECRYPT', description: 'Unmask PII' },
    { name: 'ALERTS_MANAGE', description: 'Manage alerts' }, { name: 'CHAT_ACCESS', description: 'Assistant' },
  ] });
});

const rowOf = async (username) => (await screen.findByText(`@${username}`)).closest('tr');

describe('UsersPage — staff directory', () => {
  it('lists staff with role and ACTIVE/DISABLED status', async () => {
    render(<UsersPage />);
    const tiru = await rowOf('tiruwork');
    expect(within(tiru).getByText('ACTIVE')).toBeInTheDocument();
    const hilwa = await rowOf('hilwa');
    expect(within(hilwa).getByText('DISABLED')).toBeInTheDocument();
  });

  it('Disable sends enabled=false and reloads', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    const tiru = await rowOf('tiruwork');
    await user.click(within(tiru).getByRole('button', { name: 'Disable' }));
    expect(usersApi.toggleStatus).toHaveBeenCalledWith(1, false);
    await waitFor(() => expect(usersApi.getUsers).toHaveBeenCalledTimes(2));
  });

  it('Enable sends enabled=true', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    const hilwa = await rowOf('hilwa');
    await user.click(within(hilwa).getByRole('button', { name: 'Enable' }));
    expect(usersApi.toggleStatus).toHaveBeenCalledWith(3, true);
  });

  it('status change failure is reported to the admin (e.g. last active admin)', async () => {
    usersApi.toggleStatus.mockImplementation(async () => {
      throw { response: { status: 400, data: { message: 'Cannot disable the last active administrator' } } };
    });
    const user = userEvent.setup();
    render(<UsersPage />);
    const tiru = await rowOf('tiruwork');
    await user.click(within(tiru).getByRole('button', { name: 'Disable' }));
    expect(await screen.findByText('Failed to update status: Cannot disable the last active administrator')).toBeInTheDocument();
  });

  it('an admin cannot disable their own account from the UI', async () => {
    render(<UsersPage />, { ...PERSONAS.admin, username: 'tiruwork' });
    const tiru = await rowOf('tiruwork');
    expect(within(tiru).getByRole('button', { name: 'Disable' })).toBeDisabled();
  });

  it('shows a badge for accounts that must change their password', async () => {
    usersApi.getUsers.mockResolvedValue({ data: [{ ...users[0], passwordChangeRequired: true }, users[1]] });
    render(<UsersPage />);
    const tiru = await rowOf('tiruwork');
    expect(within(tiru).getByText(/password reset pending/i)).toBeInTheDocument();
  });

  it('Edit Roles pre-selects current roles and saves the new selection', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    const hilwa = await rowOf('hilwa');
    await user.click(within(hilwa).getByRole('button', { name: /edit roles/i }));

    const save = await screen.findByRole('button', { name: /save role assignment/i });
    const modal = save.closest('div[class*="fixed"]') || document.body;
    const boxes = within(modal).getAllByRole('checkbox');
    const auditor = boxes.find((b) => b.closest('label')?.textContent.includes('ROLE_AUDITOR'));
    const support = boxes.find((b) => b.closest('label')?.textContent.includes('ROLE_SUPPORT'));
    expect(auditor).toBeChecked();
    expect(support).not.toBeChecked();

    await user.click(support);
    await user.click(save);
    expect(usersApi.updateRoles).toHaveBeenCalledWith(3, ['ROLE_AUDITOR', 'ROLE_SUPPORT']);
  });
});

describe('UsersPage — Add Staff Account', () => {
  const openAndFill = async (user) => {
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('button', { name: /add staff account/i }));
    await user.type(screen.getByPlaceholderText('e.g. Abebe Bikila'), 'Abebe Bikila');
    await user.type(screen.getByPlaceholderText('e.g. abebe'), 'abebe');
    await user.type(screen.getByPlaceholderText('e.g. abebe@nibbank.et'), 'abebe@nibbank.et');
    await user.type(screen.getByPlaceholderText('Temporary password'), 'Temp#Pass2026');
  };

  it('weak temporary password is rejected client-side (checklist + no API call)', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('button', { name: /add staff account/i }));
    await user.type(screen.getByPlaceholderText('e.g. Abebe Bikila'), 'Abebe Bikila');
    await user.type(screen.getByPlaceholderText('e.g. abebe'), 'abebe');
    await user.type(screen.getByPlaceholderText('e.g. abebe@nibbank.et'), 'abebe@nibbank.et');
    await user.type(screen.getByPlaceholderText('Temporary password'), 'password1');
    expect(screen.getByRole('list', { name: /password requirements/i })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /create account/i }));
    expect(await screen.findByText(/does not meet the password policy/i)).toBeInTheDocument();
    expect(usersApi.createUser).not.toHaveBeenCalled();
  });

  it('invalid username is rejected client-side', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('button', { name: /add staff account/i }));
    await user.type(screen.getByPlaceholderText('e.g. Abebe Bikila'), 'X');
    await user.type(screen.getByPlaceholderText('e.g. abebe'), 'ab<script>');
    await user.type(screen.getByPlaceholderText('e.g. abebe@nibbank.et'), 'x@nibbank.et');
    await user.type(screen.getByPlaceholderText('Temporary password'), 'Temp#Pass2026');
    await user.click(screen.getByRole('button', { name: /create account/i }));
    expect(await screen.findByText(/username must be 3–50 characters/i)).toBeInTheDocument();
    expect(usersApi.createUser).not.toHaveBeenCalled();
  });

  it('creates the account with default ROLE_OPERATOR and reloads', async () => {
    const user = userEvent.setup();
    await openAndFill(user);
    await user.click(screen.getByRole('button', { name: /create account/i }));
    await waitFor(() => expect(usersApi.createUser).toHaveBeenCalledWith(expect.objectContaining({
      username: 'abebe', fullName: 'Abebe Bikila', email: 'abebe@nibbank.et', password: 'Temp#Pass2026', roles: ['ROLE_OPERATOR'],
    })));
    await waitFor(() => expect(screen.queryByRole('button', { name: /create account/i })).not.toBeInTheDocument());
  });

  it('shows the backend error (e.g. duplicate username) and keeps the modal open', async () => {
    usersApi.createUser.mockRejectedValue({ response: { data: { error: 'Username already exists: abebe' } } });
    const user = userEvent.setup();
    await openAndFill(user);
    await user.click(screen.getByRole('button', { name: /create account/i }));
    expect(await screen.findByText('Username already exists: abebe')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /create account/i })).toBeInTheDocument();
  });

  it('required fields are marked required', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('button', { name: /add staff account/i }));
    for (const ph of ['e.g. Abebe Bikila', 'e.g. abebe', 'e.g. abebe@nibbank.et', 'Temporary password']) {
      expect(screen.getByPlaceholderText(ph)).toBeRequired();
    }
  });

  it('security: the temporary password field is masked', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('button', { name: /add staff account/i }));
    expect(screen.getByPlaceholderText('Temporary password')).toHaveAttribute('type', 'password');
  });

  it('security: email field uses type=email', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('button', { name: /add staff account/i }));
    expect(screen.getByPlaceholderText('e.g. abebe@nibbank.et')).toHaveAttribute('type', 'email');
  });
});

describe('UsersPage — admin password reset', () => {
  const openReset = async (user, username) => {
    render(<UsersPage />);
    const row = await rowOf(username);
    await user.click(within(row).getByRole('button', { name: /reset password/i }));
    return screen.getByRole('dialog', { name: new RegExp(`reset password for @${username}`, 'i') });
  };

  it('requires a policy-compliant, confirmed password before calling the API', async () => {
    const user = userEvent.setup();
    const dialog = await openReset(user, 'hilwa');
    const submit = within(dialog).getByRole('button', { name: /^reset password$/i });
    expect(submit).toBeDisabled();

    await user.type(within(dialog).getByLabelText(/^temporary password$/i), 'Hilwa#Password1'); // contains username
    await user.type(within(dialog).getByLabelText(/confirm temporary password/i), 'Hilwa#Password1');
    expect(submit).toBeDisabled();
    expect(within(dialog).getByText('Does not contain the username').closest('li')).toHaveAttribute('data-ok', 'false');
    expect(usersApi.resetPassword).not.toHaveBeenCalled();
  });

  it('resets with a valid password, closes, toasts and reloads', async () => {
    const user = userEvent.setup();
    const dialog = await openReset(user, 'hilwa');
    await user.type(within(dialog).getByLabelText(/^temporary password$/i), 'Temp#Reset2026x');
    await user.type(within(dialog).getByLabelText(/confirm temporary password/i), 'Temp#Reset2026x');
    await user.click(within(dialog).getByRole('button', { name: /^reset password$/i }));

    expect(usersApi.resetPassword).toHaveBeenCalledWith(3, 'Temp#Reset2026x');
    expect(await screen.findByText(/password reset for @hilwa/i)).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    await waitFor(() => expect(usersApi.getUsers).toHaveBeenCalledTimes(2));
  });

  it('shows the backend rejection inside the dialog', async () => {
    usersApi.resetPassword.mockImplementation(async () => {
      throw { response: { status: 400, data: { message: 'Password was used recently' } } };
    });
    const user = userEvent.setup();
    const dialog = await openReset(user, 'hilwa');
    await user.type(within(dialog).getByLabelText(/^temporary password$/i), 'Temp#Reset2026x');
    await user.type(within(dialog).getByLabelText(/confirm temporary password/i), 'Temp#Reset2026x');
    await user.click(within(dialog).getByRole('button', { name: /^reset password$/i }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Password was used recently');
  });
});

const apiError = (status, message) => async () => {
  throw { response: { status, data: { code: status === 409 ? 'CONFLICT' : 'BAD_REQUEST', message } } };
};

describe('UsersPage — edit profile & delete (soft)', () => {
  beforeEach(() => {
    usersApi.updateUser.mockReset().mockResolvedValue({ data: {} });
    usersApi.deleteUser.mockReset().mockResolvedValue({ status: 204 });
  });

  it('edits a profile and reloads the directory', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await user.click(within(await rowOf('hilwa')).getByRole('button', { name: 'Edit profile' }));
    const dialog = screen.getByRole('dialog', { name: 'Edit profile · @hilwa' });
    const fullName = within(dialog).getByLabelText(/full name/i);
    expect(fullName).toHaveValue('Hilwa Bahru');
    await user.clear(fullName);
    await user.type(fullName, 'Hilwa B. Bahru');
    await user.click(within(dialog).getByRole('button', { name: 'Save profile' }));
    await waitFor(() => expect(usersApi.updateUser).toHaveBeenCalledWith(3, {
      fullName: 'Hilwa B. Bahru', email: 'hilwa@nibbank.et', department: 'Risk & Compliance Audit',
    }));
    await waitFor(() => expect(usersApi.getUsers).toHaveBeenCalledTimes(2));
    expect(screen.queryByRole('dialog', { name: 'Edit profile · @hilwa' })).toBeNull();
  });

  it('shows the backend 400 (e.g. duplicate e-mail) and keeps the dialog open', async () => {
    usersApi.updateUser.mockImplementation(apiError(400, 'Email already exists: tiruwork@nibbank.et'));
    const user = userEvent.setup();
    render(<UsersPage />);
    await user.click(within(await rowOf('hilwa')).getByRole('button', { name: 'Edit profile' }));
    const dialog = screen.getByRole('dialog', { name: 'Edit profile · @hilwa' });
    const email = within(dialog).getByLabelText(/e-mail/i);
    await user.clear(email);
    await user.type(email, 'tiruwork@nibbank.et');
    await user.click(within(dialog).getByRole('button', { name: 'Save profile' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Email already exists');
  });

  it('rejects an invalid e-mail client-side without calling the API', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await user.click(within(await rowOf('hilwa')).getByRole('button', { name: 'Edit profile' }));
    const dialog = screen.getByRole('dialog', { name: 'Edit profile · @hilwa' });
    const email = within(dialog).getByLabelText(/e-mail/i);
    await user.clear(email);
    await user.type(email, 'not-an-email');
    await user.click(within(dialog).getByRole('button', { name: 'Save profile' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent(/valid e-mail/i);
    expect(usersApi.updateUser).not.toHaveBeenCalled();
  });

  it('delete explains the soft delete, calls the API and reloads', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await user.click(within(await rowOf('hilwa')).getByRole('button', { name: 'Delete user' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete @hilwa' });
    expect(within(dialog).getByText(/username can never be reused/i)).toBeInTheDocument();
    expect(within(dialog).getByText(/audit history .* is kept/i)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: 'Delete account' }));
    await waitFor(() => expect(usersApi.deleteUser).toHaveBeenCalledWith(3));
    await waitFor(() => expect(usersApi.getUsers).toHaveBeenCalledTimes(2));
  });

  it('the signed-in administrator cannot delete their own account', async () => {
    usersApi.getUsers.mockResolvedValue({ data: [...users, { id: 9, username: 'admin', fullName: 'Nib Administrator', email: 'admin@nibbank.et', enabled: true, roles: ['ROLE_ADMIN'] }] });
    render(<UsersPage />);
    const self = await rowOf('admin');
    const del = within(self).getByRole('button', { name: 'Delete user' });
    expect(del).toBeDisabled();
    expect(del).toHaveAttribute('title', 'You cannot delete your own account');
  });

  it('a refused delete (e.g. last administrator) shows the backend message', async () => {
    usersApi.deleteUser.mockImplementation(apiError(400, 'Cannot delete the last active administrator'));
    const user = userEvent.setup();
    render(<UsersPage />);
    await user.click(within(await rowOf('tiruwork')).getByRole('button', { name: 'Delete user' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete @tiruwork' });
    await user.click(within(dialog).getByRole('button', { name: 'Delete account' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Cannot delete the last active administrator');
  });
});

describe('UsersPage — role edit & delete', () => {
  const permissionList = ['LOGS_VIEW', 'LOGS_EXPORT', 'SERVERS_MANAGE', 'PII_DECRYPT', 'ALERTS_MANAGE', 'CHAT_ACCESS']
    .map((name) => ({ id: name, name, description: name }));
  const rolesWithIds = [
    { id: 1, name: 'ROLE_ADMIN', description: 'Admins', permissions: permissionList.map((p) => p.name) },
    { id: 2, name: 'ROLE_OPERATOR', description: 'Operators', permissions: ['LOGS_VIEW', 'ALERTS_MANAGE'] },
    { id: 7, name: 'ROLE_SUPERVISOR', description: 'Shift supervisor', permissions: ['LOGS_VIEW'] },
  ];

  beforeEach(() => {
    rolesApi.getRoles.mockResolvedValue({ data: rolesWithIds });
    rolesApi.getPermissions.mockResolvedValue({ data: permissionList });
    rolesApi.updateRole.mockReset().mockResolvedValue({ data: {} });
    rolesApi.deleteRole.mockReset().mockResolvedValue({ status: 204 });
  });

  const openRolesTab = async (user) => {
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('tab', { name: /roles/i }));
  };

  it('edits a role description and permissions', async () => {
    const user = userEvent.setup();
    await openRolesTab(user);
    await user.click(screen.getByRole('button', { name: 'Edit role ROLE_SUPERVISOR' }));
    const dialog = screen.getByRole('dialog', { name: 'Edit role · ROLE_SUPERVISOR' });
    await user.click(within(dialog).getByRole('checkbox', { name: /LOGS_EXPORT/ }));
    const desc = within(dialog).getByLabelText('Description');
    await user.clear(desc);
    await user.type(desc, 'Supervisors with export');
    await user.click(within(dialog).getByRole('button', { name: 'Save role' }));
    await waitFor(() => expect(rolesApi.updateRole).toHaveBeenCalledWith(7, {
      description: 'Supervisors with export', permissions: ['LOGS_VIEW', 'LOGS_EXPORT'],
    }));
  });

  it('ROLE_ADMIN permissions are locked (description only)', async () => {
    const user = userEvent.setup();
    await openRolesTab(user);
    await user.click(screen.getByRole('button', { name: 'Edit role ROLE_ADMIN' }));
    const dialog = screen.getByRole('dialog', { name: 'Edit role · ROLE_ADMIN' });
    expect(within(dialog).getByText(/always holds every permission/i)).toBeInTheDocument();
    for (const box of within(dialog).getAllByRole('checkbox')) {
      expect(box).toBeDisabled();
      expect(box).toBeChecked();
    }
  });

  it('a role must keep at least one permission', async () => {
    const user = userEvent.setup();
    await openRolesTab(user);
    await user.click(screen.getByRole('button', { name: 'Edit role ROLE_SUPERVISOR' }));
    const dialog = screen.getByRole('dialog', { name: 'Edit role · ROLE_SUPERVISOR' });
    await user.click(within(dialog).getByRole('checkbox', { name: /LOGS_VIEW/ }));
    await user.click(within(dialog).getByRole('button', { name: 'Save role' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent(/at least one permission/i);
    expect(rolesApi.updateRole).not.toHaveBeenCalled();
  });

  it('built-in roles cannot be deleted; custom roles can', async () => {
    const user = userEvent.setup();
    await openRolesTab(user);
    expect(screen.getByRole('button', { name: 'Delete role ROLE_ADMIN' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete role ROLE_OPERATOR' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Delete role ROLE_SUPERVISOR' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete role · ROLE_SUPERVISOR' });
    await user.click(within(dialog).getByRole('button', { name: 'Delete role' }));
    await waitFor(() => expect(rolesApi.deleteRole).toHaveBeenCalledWith(7));
  });

  it('a role still assigned to staff shows the 409 message', async () => {
    rolesApi.deleteRole.mockImplementation(apiError(409, 'Role ROLE_SUPERVISOR is still assigned to 2 users'));
    const user = userEvent.setup();
    await openRolesTab(user);
    await user.click(screen.getByRole('button', { name: 'Delete role ROLE_SUPERVISOR' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete role · ROLE_SUPERVISOR' });
    await user.click(within(dialog).getByRole('button', { name: 'Delete role' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('still assigned to 2 users');
  });
});

describe('UsersPage — split dialogs keep no stale state', () => {
  it('a cancelled "Add staff account" form is not pre-filled (no temporary password left behind)', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('button', { name: /add staff account/i }));
    await user.type(screen.getByPlaceholderText('e.g. abebe'), 'abebe');
    await user.type(screen.getByPlaceholderText('Temporary password'), 'Temp#Pass2026');
    await user.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /add staff account/i }));
    expect(screen.getByPlaceholderText('e.g. abebe')).toHaveValue('');
    expect(screen.getByPlaceholderText('Temporary password')).toHaveValue('');
  });

  it('the roles tab lists role cards with their member counts', async () => {
    const user = userEvent.setup();
    render(<UsersPage />);
    await rowOf('tiruwork');
    await user.click(screen.getByRole('tab', { name: /roles/i }));
    const panel = screen.getByRole('tabpanel', { name: 'Roles' });
    expect(within(panel).getAllByRole('listitem')).toHaveLength(4);
    expect(within(panel).getAllByText('1 user')).toHaveLength(2);
  });

  it('without the server\'s permission catalogue, roles cannot be created or edited (no invented list)', async () => {
    rolesApi.getPermissions.mockRejectedValue({ response: { status: 500, data: { message: 'catalogue down' } } });
    renderWithProviders(<UsersPage />);
    expect(await screen.findByText('catalogue down')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /create role/i })).toBeDisabled();
  });
});

describe('UsersPage — sign-in lockouts', () => {
  const locked = [
    { ...users[0] },
    { id: 4, username: 'bekele', fullName: 'Bekele Dinsa', email: 'bekele@nibbank.et', enabled: true, roles: ['ROLE_OPERATOR'], locked: true },
  ];

  it('marks a locked-out account and offers an unlock that leaves the password alone', async () => {
    const user = userEvent.setup();
    usersApi.getUsers.mockResolvedValue({ data: locked });
    render(<UsersPage />);

    const row = await rowOf('bekele');
    expect(within(row).getByText('LOCKED OUT')).toBeInTheDocument();

    await user.click(within(row).getByRole('button', { name: /unlock bekele/i }));

    await waitFor(() => expect(usersApi.unlockUser).toHaveBeenCalledWith(4));
    expect(usersApi.resetPassword).not.toHaveBeenCalled();
  });

  it('offers no unlock for an account that is not locked', async () => {
    usersApi.getUsers.mockResolvedValue({ data: locked });
    render(<UsersPage />);
    const row = await rowOf('tiruwork');
    expect(within(row).queryByRole('button', { name: /unlock/i })).toBeNull();
  });

  it('clears every lockout, which is the only way back for a throttled address', async () => {
    const user = userEvent.setup();
    usersApi.clearLockouts.mockResolvedValue({ data: { cleared: 3 } });
    render(<UsersPage />);

    await user.click(await screen.findByRole('button', { name: /clear lockouts/i }));

    await waitFor(() => expect(usersApi.clearLockouts).toHaveBeenCalled());
    expect(await screen.findByText(/3 lockouts cleared/i)).toBeInTheDocument();
  });
});
