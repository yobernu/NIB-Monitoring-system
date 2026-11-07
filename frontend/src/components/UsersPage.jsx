import React, { useEffect, useId, useState } from 'react';
import { KeyRound, Pencil, PlusCircle, RefreshCw, Shield, ShieldCheck, Trash2, UserCheck, UserCog, UserPlus, UserX, Users } from 'lucide-react';
import { usersApi, rolesApi, getErrorMessage } from '../api/client';
import { useToast } from './Toast';
import { useAuth } from '../auth/AuthContext';
import { evaluatePassword, USERNAME_PATTERN } from '../auth/passwordPolicy';
import PasswordChecklist from './PasswordChecklist';
import ResetPasswordModal from './ResetPasswordModal';
import Modal from './Modal';
import CheckCard, { FormError, BUILT_IN_ROLES } from './users/CheckCard';
import EditProfileModal from './users/EditProfileModal';
import DeleteUserModal from './users/DeleteUserModal';
import { EditRoleModal, DeleteRoleModal } from './users/RoleModals';
import {
  Avatar, Badge, Button, Card, EmptyState, Field, IconButton, Input, PageHeader, Skeleton, StatCard, StatusBadge,
  Table, Tabs, TBody, TD, TH, THead, TR,
} from './ui';

const DEFAULT_PERMISSIONS = [
  { name: 'LOGS_VIEW', description: 'View server logs and transaction records' },
  { name: 'LOGS_EXPORT', description: 'Export log datasets to CSV/JSON format' },
  { name: 'SERVERS_MANAGE', description: 'Manage server nodes, view telemetry, inspect health' },
  { name: 'PII_DECRYPT', description: 'Unmask and inspect sensitive customer PII' },
  { name: 'ALERTS_MANAGE', description: 'Manage, acknowledge, and resolve security alerts' },
  { name: 'CHAT_ACCESS', description: 'Access conversational AI chatbot assistant' },
];

const EMPTY_USER = Object.freeze({
  username: '',
  password: '',
  fullName: '',
  email: '',
  department: 'Operations & IT',
  roles: ['ROLE_OPERATOR'],
});

const EMPTY_ROLE = Object.freeze({ name: '', description: '', permissions: ['LOGS_VIEW'] });

const ROLE_TONES = { ROLE_ADMIN: 'primary', ROLE_OPERATOR: 'info', ROLE_AUDITOR: 'success', ROLE_SUPPORT: 'accent' };

function RoleBadge({ role }) {
  return <Badge tone={ROLE_TONES[role] || 'neutral'}>{role.replace(/^ROLE_/, '')}</Badge>;
}

function formatDateTime(value) {
  return value ? String(value).replace('T', ' ').substring(0, 16) : null;
}

export default function UsersPage() {
  const toast = useToast();
  const { user: currentUser } = useAuth();
  const [tab, setTab] = useState('staff');
  const [resetTarget, setResetTarget] = useState(null);
  const [users, setUsers] = useState([]);
  const [availableRoles, setAvailableRoles] = useState([]);
  const [availablePermissions, setAvailablePermissions] = useState([]);
  const [loading, setLoading] = useState(false);
  const [actionLoading, setActionLoading] = useState(null);

  const [isAddModalOpen, setIsAddModalOpen] = useState(false);
  const [newUser, setNewUser] = useState({ ...EMPTY_USER });
  const [addError, setAddError] = useState(null);

  const [editingUser, setEditingUser] = useState(null);
  const [selectedRoles, setSelectedRoles] = useState([]);

  const [profileTarget, setProfileTarget] = useState(null);
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [roleEditTarget, setRoleEditTarget] = useState(null);
  const [roleDeleteTarget, setRoleDeleteTarget] = useState(null);

  const [isRoleModalOpen, setIsRoleModalOpen] = useState(false);
  const [newRole, setNewRole] = useState({ ...EMPTY_ROLE });
  const [roleError, setRoleError] = useState(null);

  const passwordRulesId = useId();

  const loadData = async () => {
    setLoading(true);
    try {
      const [uRes, rRes, pRes] = await Promise.all([
        usersApi.getUsers(),
        rolesApi.getRoles(),
        rolesApi.getPermissions().catch(() => ({ data: [] })),
      ]);
      setUsers(uRes.data || []);
      setAvailableRoles(rRes.data || []);
      setAvailablePermissions(pRes.data && pRes.data.length > 0 ? pRes.data : DEFAULT_PERMISSIONS);
    } catch (err) {
      console.error('Failed to load users, roles, or permissions', err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, []);

  const handleToggleStatus = async (user) => {
    setActionLoading('status_' + user.id);
    try {
      await usersApi.toggleStatus(user.id, !user.enabled);
      toast.success(`@${user.username} ${user.enabled ? 'disabled' : 'enabled'}.`);
      await loadData();
    } catch (err) {
      toast.error('Failed to update status: ' + getErrorMessage(err));
    } finally {
      setActionLoading(null);
    }
  };

  const handleOpenEditRoles = (user) => {
    setEditingUser(user);
    setSelectedRoles(user.roles || []);
  };

  const handleSaveRoles = async () => {
    if (!editingUser) return;
    setActionLoading('save_roles');
    try {
      await usersApi.updateRoles(editingUser.id, selectedRoles);
      toast.success(`Roles updated for @${editingUser.username}.`);
      setEditingUser(null);
      await loadData();
    } catch (err) {
      toast.error('Failed to update roles: ' + getErrorMessage(err));
    } finally {
      setActionLoading(null);
    }
  };

  const newUserPasswordRules = evaluatePassword(newUser.password, { username: newUser.username });
  const newUserPasswordOk = newUserPasswordRules.every((r) => r.ok);

  const closeAddModal = () => {
    setIsAddModalOpen(false);
    setAddError(null);
  };

  const handleCreateUser = async (e) => {
    e.preventDefault();
    setAddError(null);
    const username = newUser.username.trim();
    if (!USERNAME_PATTERN.test(username)) {
      setAddError('Username must be 3–50 characters: letters, digits, dot, underscore or hyphen.');
      return;
    }
    if (!newUserPasswordOk) {
      setAddError('The temporary password does not meet the password policy.');
      return;
    }
    setActionLoading('create_user');
    try {
      await usersApi.createUser({ ...newUser, username, fullName: newUser.fullName.trim(), email: newUser.email.trim() });
      toast.success(`Staff account @${username} created. The user must change the password at first sign-in.`);
      setIsAddModalOpen(false);
      setNewUser({ ...EMPTY_USER });
      await loadData();
    } catch (err) {
      setAddError(getErrorMessage(err, 'Account could not be created.'));
    } finally {
      setActionLoading(null);
    }
  };

  const handleCreateRole = async (e) => {
    e.preventDefault();
    setRoleError(null);
    setActionLoading('create_role');
    try {
      await rolesApi.createRole(newRole);
      toast.success('Role created.');
      setIsRoleModalOpen(false);
      setNewRole({ ...EMPTY_ROLE });
      await loadData();
    } catch (err) {
      setRoleError(getErrorMessage(err, 'Role could not be created.'));
    } finally {
      setActionLoading(null);
    }
  };

  const activeCount = users.filter((u) => u.enabled).length;
  const isSelf = (u) => Boolean(currentUser?.username) && u.username === currentUser.username;
  const usersWithRole = (roleName) => users.filter((u) => (u.roles || []).includes(roleName)).length;

  return (
    <div className="space-y-6">
      <PageHeader
        description="Manage staff accounts, sign-in access and role-based permissions."
        actions={
          <>
            <IconButton icon={RefreshCw} label="Refresh users" variant="secondary" onClick={loadData} />
            <Button variant="secondary" icon={PlusCircle} onClick={() => setIsRoleModalOpen(true)}>
              Create role
            </Button>
            <Button icon={UserPlus} onClick={() => setIsAddModalOpen(true)}>
              Add staff account
            </Button>
          </>
        }
      />

      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard label="Total accounts" value={users.length} icon={Users} tone="primary" />
        <StatCard label="Active" value={activeCount} icon={UserCheck} tone="success" />
        <StatCard label="Disabled" value={users.length - activeCount} icon={UserX} tone="danger" />
        <StatCard label="Roles" value={availableRoles.length} icon={ShieldCheck} tone="accent" />
      </div>

      <Card padded={false}>
        <div className="px-5 pt-2">
          <Tabs
            label="User management sections"
            value={tab}
            onChange={setTab}
            tabs={[
              { id: 'staff', label: 'Staff', count: users.length },
              { id: 'roles', label: 'Roles', count: availableRoles.length },
            ]}
          />
        </div>

        {tab === 'staff' && (
          <div role="tabpanel" aria-label="Staff">
            <Table caption="Staff accounts">
              <THead>
                <tr>
                  <TH>Staff member</TH>
                  <TH>Username</TH>
                  <TH className="hidden xl:table-cell">Department</TH>
                  <TH>Roles</TH>
                  <TH>Status</TH>
                  <TH className="hidden 2xl:table-cell">Last sign-in</TH>
                  <TH align="right">Actions</TH>
                </tr>
              </THead>
              <TBody>
                {loading && users.length === 0 ? (
                  [0, 1, 2].map((i) => (
                    <tr key={i}>
                      <TD colSpan={7}>
                        <Skeleton className="h-8 w-full" />
                      </TD>
                    </tr>
                  ))
                ) : users.length === 0 ? (
                  <tr>
                    <TD colSpan={7}>
                      <EmptyState icon={Users} title="No users registered in system." />
                    </TD>
                  </tr>
                ) : (
                  users.map((user) => {
                    const selfDisable = isSelf(user) && user.enabled;
                    return (
                      <TR key={user.id}>
                        <TD>
                          <div className="flex items-center gap-3 min-w-[200px]">
                            <Avatar name={user.fullName || user.username} size="sm" />
                            <div className="min-w-0">
                              <div className="font-medium text-fg truncate">{user.fullName}</div>
                              <div className="text-xs text-muted truncate">{user.email}</div>
                            </div>
                          </div>
                        </TD>
                        <TD className="font-mono text-sm text-primary whitespace-nowrap">@{user.username}</TD>
                        <TD className="hidden xl:table-cell text-muted">
                          <span className="block max-w-[12rem] truncate" title={user.department || 'General Operations'}>
                            {user.department || 'General Operations'}
                          </span>
                        </TD>
                        <TD>
                          <div className="flex flex-wrap gap-1">
                            {(user.roles || []).map((r) => (
                              <RoleBadge key={r} role={r} />
                            ))}
                          </div>
                        </TD>
                        <TD>
                          <div className="flex flex-col items-start gap-1">
                            <StatusBadge status={user.enabled ? 'ACTIVE' : 'DISABLED'} />
                            {user.passwordChangeRequired && (
                              <Badge tone="warning" title="Must change password at next sign-in">PASSWORD RESET PENDING</Badge>
                            )}
                          </div>
                        </TD>
                        <TD className="hidden 2xl:table-cell text-xs text-muted whitespace-nowrap tabular">{formatDateTime(user.lastLoginAt) || '—'}</TD>
                        <TD align="right">
                          <div className="flex items-center justify-end gap-1.5 whitespace-nowrap">
                            <Button
                              size="xs"
                              variant={user.enabled ? 'danger-soft' : 'soft'}
                              loading={actionLoading === 'status_' + user.id}
                              disabled={selfDisable}
                              title={selfDisable ? 'You cannot disable your own account' : undefined}
                              onClick={() => handleToggleStatus(user)}
                            >
                              {user.enabled ? 'Disable' : 'Enable'}
                            </Button>
                            <IconButton size="sm" variant="secondary" icon={UserCog} label="Edit profile" onClick={() => setProfileTarget(user)} />
                            <IconButton size="sm" variant="secondary" icon={Shield} label="Edit Roles" onClick={() => handleOpenEditRoles(user)} />
                            <IconButton size="sm" variant="secondary" icon={KeyRound} label="Reset Password" onClick={() => setResetTarget(user)} />
                            <IconButton
                              size="sm"
                              variant="danger-soft"
                              icon={Trash2}
                              label="Delete user"
                              disabled={isSelf(user)}
                              title={isSelf(user) ? 'You cannot delete your own account' : 'Delete user'}
                              onClick={() => setDeleteTarget(user)}
                            />
                          </div>
                        </TD>
                      </TR>
                    );
                  })
                )}
              </TBody>
            </Table>
          </div>
        )}

        {tab === 'roles' && (
          <div role="tabpanel" aria-label="Roles" className="p-5">
            {availableRoles.length === 0 ? (
              <EmptyState icon={ShieldCheck} title="No roles defined." />
            ) : (
              <ul className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
                {availableRoles.map((r) => (
                  <li key={r.name} className="rounded-xl border border-line p-4">
                    <div className="flex items-start justify-between gap-3">
                      <div className="min-w-0">
                        <p className="font-semibold text-fg break-words">{r.name.replace(/^ROLE_/, '')}</p>
                        <p className="text-xs text-muted font-mono">{r.name}</p>
                      </div>
                      <Badge tone="neutral">
                        {usersWithRole(r.name)} {usersWithRole(r.name) === 1 ? 'user' : 'users'}
                      </Badge>
                    </div>
                    {r.description && <p className="text-sm text-muted mt-2">{r.description}</p>}
                    <div className="mt-3 flex items-center gap-2">
                      <Button size="xs" variant="secondary" icon={Pencil} aria-label={`Edit role ${r.name}`} onClick={() => setRoleEditTarget(r)}>
                        Edit
                      </Button>
                      <Button
                        size="xs"
                        variant="danger-soft"
                        icon={Trash2}
                        aria-label={`Delete role ${r.name}`}
                        disabled={BUILT_IN_ROLES.includes(r.name)}
                        title={BUILT_IN_ROLES.includes(r.name) ? 'Built-in roles cannot be deleted' : undefined}
                        onClick={() => setRoleDeleteTarget(r)}
                      >
                        Delete
                      </Button>
                    </div>
                    <div className="mt-3 flex flex-wrap gap-1.5" aria-label={`Permissions of ${r.name}`}>
                      {(r.permissions || []).length === 0 ? (
                        <span className="text-xs text-subtle">No permissions</span>
                      ) : (
                        (r.permissions || []).map((p) => {
                          const name = typeof p === 'string' ? p : p?.name;
                          return name ? <Badge key={name} tone="primary">{name}</Badge> : null;
                        })
                      )}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}
      </Card>

      {profileTarget && (
        <EditProfileModal user={profileTarget} onClose={() => setProfileTarget(null)} onSaved={loadData} />
      )}
      {deleteTarget && (
        <DeleteUserModal user={deleteTarget} onClose={() => setDeleteTarget(null)} onDeleted={loadData} />
      )}
      {roleEditTarget && (
        <EditRoleModal role={roleEditTarget} permissions={availablePermissions} onClose={() => setRoleEditTarget(null)} onSaved={loadData} />
      )}
      {roleDeleteTarget && (
        <DeleteRoleModal role={roleDeleteTarget} onClose={() => setRoleDeleteTarget(null)} onDeleted={loadData} />
      )}

      {/* Edit roles */}
      {editingUser && (
        <Modal
          title={`Edit roles · ${editingUser.fullName || editingUser.username}`}
          description={`Select the roles assigned to @${editingUser.username}. Changes apply immediately to active sessions.`}
          onClose={() => setEditingUser(null)}
          icon={
            <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
              <ShieldCheck className="w-4 h-4" aria-hidden="true" />
            </span>
          }
        >
          <div className="space-y-2 max-h-72 overflow-y-auto scroll-thin pr-1">
            {availableRoles.map((r) => {
              const rName = r.name;
              const isSelected = selectedRoles.includes(rName);
              return (
                <CheckCard
                  key={rName}
                  checked={isSelected}
                  onChange={(checked) =>
                    setSelectedRoles(checked ? [...selectedRoles, rName] : selectedRoles.filter((item) => item !== rName))
                  }
                  title={rName}
                  description={r.description}
                  aside={<RoleBadge role={rName} />}
                />
              );
            })}
          </div>
          <div className="flex flex-wrap justify-end gap-2 pt-4 mt-4 border-t border-line">
            <Button variant="secondary" onClick={() => setEditingUser(null)}>
              Cancel
            </Button>
            <Button onClick={handleSaveRoles} loading={actionLoading === 'save_roles'}>
              Save Role Assignment
            </Button>
          </div>
        </Modal>
      )}

      {/* Create role */}
      {isRoleModalOpen && (
        <Modal
          title="Create role"
          description="Define a custom role and the permissions it grants."
          onClose={() => setIsRoleModalOpen(false)}
          maxWidth="max-w-lg"
          icon={
            <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
              <PlusCircle className="w-4 h-4" aria-hidden="true" />
            </span>
          }
        >
          <form onSubmit={handleCreateRole} className="space-y-4">
            <FormError>{roleError}</FormError>
            <Field label="Role name" required hint="The ROLE_ prefix is added automatically if omitted.">
              {(id) => (
                <Input
                  id={id}
                  type="text"
                  required
                  maxLength={50}
                  placeholder="e.g. ROLE_SUPERVISOR"
                  value={newRole.name}
                  onChange={(e) => setNewRole({ ...newRole, name: e.target.value })}
                  className="uppercase font-mono"
                />
              )}
            </Field>
            <Field label="Description">
              {(id) => (
                <Input
                  id={id}
                  type="text"
                  maxLength={255}
                  placeholder="e.g. Senior supervisor with review and export access"
                  value={newRole.description}
                  onChange={(e) => setNewRole({ ...newRole, description: e.target.value })}
                />
              )}
            </Field>
            <fieldset>
              <legend className="text-sm font-medium text-fg mb-2">Permissions</legend>
              <div className="space-y-2 max-h-56 overflow-y-auto scroll-thin pr-1">
                {availablePermissions.map((perm) => (
                  <CheckCard
                    key={perm.name}
                    checked={newRole.permissions.includes(perm.name)}
                    onChange={(checked) =>
                      setNewRole({
                        ...newRole,
                        permissions: checked
                          ? [...newRole.permissions, perm.name]
                          : newRole.permissions.filter((p) => p !== perm.name),
                      })
                    }
                    title={perm.name}
                    description={perm.description}
                  />
                ))}
              </div>
            </fieldset>
            <div className="flex flex-wrap justify-end gap-2 pt-4 border-t border-line">
              <Button variant="secondary" onClick={() => setIsRoleModalOpen(false)}>
                Cancel
              </Button>
              <Button type="submit" icon={PlusCircle} loading={actionLoading === 'create_role'}>
                Create Role
              </Button>
            </div>
          </form>
        </Modal>
      )}

      {/* Add staff account */}
      {isAddModalOpen && (
        <Modal
          title="Create staff account"
          description="The staff member must change this temporary password at first sign-in."
          onClose={closeAddModal}
          maxWidth="max-w-xl"
          icon={
            <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
              <UserPlus className="w-4 h-4" aria-hidden="true" />
            </span>
          }
        >
          <form onSubmit={handleCreateUser} className="space-y-4">
            <FormError>{addError}</FormError>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <Field label="Full name" required>
                {(id) => (
                  <Input
                    id={id}
                    type="text"
                    required
                    maxLength={100}
                    placeholder="e.g. Abebe Bikila"
                    value={newUser.fullName}
                    onChange={(e) => setNewUser({ ...newUser, fullName: e.target.value })}
                  />
                )}
              </Field>
              <Field label="Username" required hint="3–50 characters: letters, digits, . _ -">
                {(id) => (
                  <Input
                    id={id}
                    type="text"
                    required
                    placeholder="e.g. abebe"
                    maxLength={50}
                    autoComplete="off"
                    value={newUser.username}
                    onChange={(e) => setNewUser({ ...newUser, username: e.target.value })}
                  />
                )}
              </Field>
              <Field label="Email address" required>
                {(id) => (
                  <Input
                    id={id}
                    type="email"
                    required
                    maxLength={100}
                    placeholder="e.g. abebe@nibbank.et"
                    value={newUser.email}
                    onChange={(e) => setNewUser({ ...newUser, email: e.target.value })}
                  />
                )}
              </Field>
              <Field label="Department">
                {(id) => (
                  <Input
                    id={id}
                    type="text"
                    maxLength={100}
                    placeholder="e.g. Core Banking Operations"
                    value={newUser.department}
                    onChange={(e) => setNewUser({ ...newUser, department: e.target.value })}
                  />
                )}
              </Field>
            </div>

            <Field label="Temporary password" required>
              {(id) => (
                <>
                  <Input
                    id={id}
                    type="password"
                    required
                    placeholder="Temporary password"
                    autoComplete="new-password"
                    maxLength={128}
                    value={newUser.password}
                    onChange={(e) => setNewUser({ ...newUser, password: e.target.value })}
                    aria-describedby={passwordRulesId}
                  />
                  {newUser.password && <PasswordChecklist rules={newUserPasswordRules} id={passwordRulesId} />}
                </>
              )}
            </Field>

            <fieldset>
              <legend className="text-sm font-medium text-fg mb-2">Initial roles</legend>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                {availableRoles.map((r) => {
                  const rName = r.name;
                  return (
                    <CheckCard
                      key={rName}
                      checked={newUser.roles.includes(rName)}
                      onChange={(checked) =>
                        setNewUser({
                          ...newUser,
                          roles: checked ? [...newUser.roles, rName] : newUser.roles.filter((item) => item !== rName),
                        })
                      }
                      title={rName}
                    />
                  );
                })}
              </div>
            </fieldset>

            <div className="flex flex-wrap justify-end gap-2 pt-4 border-t border-line">
              <Button variant="secondary" onClick={closeAddModal}>
                Cancel
              </Button>
              <Button type="submit" icon={UserPlus} loading={actionLoading === 'create_user'}>
                Create account
              </Button>
            </div>
          </form>
        </Modal>
      )}

      {resetTarget && (
        <ResetPasswordModal
          user={resetTarget}
          onClose={() => setResetTarget(null)}
          onReset={(u) => {
            setResetTarget(null);
            toast.success(`Password reset for @${u.username}. They must change it at next sign-in.`);
            loadData();
          }}
        />
      )}
    </div>
  );
}
