import React, { useCallback, useEffect, useState } from 'react';
import { PlusCircle, RefreshCw, ShieldCheck, UserCheck, UserPlus, UserX, Users } from 'lucide-react';
import { usersApi, rolesApi, getErrorMessage } from '../api/client';
import { useToast } from './Toast';
import { useAuth } from '../auth/AuthContext';
import ResetPasswordModal from './ResetPasswordModal';
import EditProfileModal from './users/EditProfileModal';
import DeleteUserModal from './users/DeleteUserModal';
import { EditRoleModal, DeleteRoleModal } from './users/RoleModals';
import StaffTable from './users/StaffTable';
import RolesPanel from './users/RolesPanel';
import AssignRolesModal from './users/AssignRolesModal';
import CreateRoleModal from './users/CreateRoleModal';
import CreateUserModal from './users/CreateUserModal';
import { Button, Card, ErrorState, IconButton, PageHeader, StaleDataNotice, StatCard, Tabs } from './ui';

/**
 * Staff & role administration (ROLE_ADMIN). Owns the data and which dialog is open; the table, role cards and
 * dialogs live in ./users/.
 */
export default function UsersPage() {
  const toast = useToast();
  const { user: currentUser } = useAuth();
  const [tab, setTab] = useState('staff');
  const [users, setUsers] = useState([]);
  const [availableRoles, setAvailableRoles] = useState([]);
  const [availablePermissions, setAvailablePermissions] = useState([]);
  const [loading, setLoading] = useState(false);
  const [statusLoadingId, setStatusLoadingId] = useState(null);
  const [loadError, setLoadError] = useState(null);
  // { type: 'createUser' | 'createRole' | 'assignRoles' | 'profile' | 'deleteUser' | 'resetPassword' | 'editRole' | 'deleteRole', target? }
  const [dialog, setDialog] = useState(null);

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      // The permission catalogue comes from the server only: role editing is unavailable rather than offered with an
      // invented list when it cannot be loaded
      const [uRes, rRes, pRes] = await Promise.all([usersApi.getUsers(), rolesApi.getRoles(), rolesApi.getPermissions()]);
      setUsers(uRes.data || []);
      setAvailableRoles(rRes.data || []);
      setAvailablePermissions(Array.isArray(pRes.data) ? pRes.data : []);
      setLoadError(null);
    } catch (err) {
      // the last loaded accounts stay visible; the reason is shown with a Retry action
      setLoadError(getErrorMessage(err, 'Staff accounts and roles could not be loaded.'));
      console.error('Failed to load users, roles, or permissions', err);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadData();
  }, [loadData]);

  const handleToggleStatus = async (user) => {
    setStatusLoadingId(user.id);
    try {
      await usersApi.toggleStatus(user.id, !user.enabled);
      toast.success(`@${user.username} ${user.enabled ? 'disabled' : 'enabled'}.`);
      await loadData();
    } catch (err) {
      toast.error('Failed to update status: ' + getErrorMessage(err));
    } finally {
      setStatusLoadingId(null);
    }
  };

  const open = (type, target = null) => setDialog({ type, target });
  const closeDialog = () => setDialog(null);
  const is = (type) => dialog?.type === type;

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
            <Button
              variant="secondary"
              icon={PlusCircle}
              onClick={() => open('createRole')}
              disabled={availablePermissions.length === 0}
              title={availablePermissions.length === 0 ? 'The permission catalogue is not loaded; refresh first.' : undefined}
            >
              Create role
            </Button>
            <Button icon={UserPlus} onClick={() => open('createUser')}>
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

      {loadError && (users.length > 0 || availableRoles.length > 0) && (
        <StaleDataNotice message={loadError} onRetry={loadData} retrying={loading} />
      )}

      {loadError && users.length === 0 && availableRoles.length === 0 ? (
        <Card>
          <ErrorState title="Staff accounts could not be loaded" message={loadError} onRetry={loadData} retrying={loading} />
        </Card>
      ) : (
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
            <StaffTable
              users={users}
              loading={loading}
              statusLoadingId={statusLoadingId}
              isSelf={isSelf}
              onToggleStatus={handleToggleStatus}
              onEditProfile={(u) => open('profile', u)}
              onEditRoles={(u) => open('assignRoles', u)}
              onResetPassword={(u) => open('resetPassword', u)}
              onDelete={(u) => open('deleteUser', u)}
            />
          </div>
        )}

        {tab === 'roles' && (
          <div role="tabpanel" aria-label="Roles" className="p-5">
            <RolesPanel
              roles={availableRoles}
              usersWithRole={usersWithRole}
              onEdit={availablePermissions.length === 0 ? undefined : (r) => open('editRole', r)}
              onDelete={(r) => open('deleteRole', r)}
            />
          </div>
        )}
      </Card>
      )}

      {is('profile') && <EditProfileModal user={dialog.target} onClose={closeDialog} onSaved={loadData} />}
      {is('deleteUser') && <DeleteUserModal user={dialog.target} onClose={closeDialog} onDeleted={loadData} />}
      {is('editRole') && (
        <EditRoleModal role={dialog.target} permissions={availablePermissions} onClose={closeDialog} onSaved={loadData} />
      )}
      {is('deleteRole') && <DeleteRoleModal role={dialog.target} onClose={closeDialog} onDeleted={loadData} />}
      {is('assignRoles') && (
        <AssignRolesModal user={dialog.target} roles={availableRoles} onClose={closeDialog} onSaved={loadData} />
      )}
      {is('createRole') && <CreateRoleModal permissions={availablePermissions} onClose={closeDialog} onCreated={loadData} />}
      {is('createUser') && <CreateUserModal roles={availableRoles} onClose={closeDialog} onCreated={loadData} />}
      {is('resetPassword') && (
        <ResetPasswordModal
          user={dialog.target}
          onClose={closeDialog}
          onReset={(u) => {
            closeDialog();
            toast.success(`Password reset for @${u.username}. They must change it at next sign-in.`);
            loadData();
          }}
        />
      )}
    </div>
  );
}
