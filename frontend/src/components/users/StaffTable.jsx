import React from 'react';
import { KeyRound, LockOpen, Shield, Trash2, UserCog, Users } from 'lucide-react';
import { Avatar, Badge, Button, EmptyState, IconButton, Skeleton, StatusBadge, Table, TBody, TD, TH, THead, TR } from '../ui';
import RoleBadge from './RoleBadge';

function formatDateTime(value) {
  return value ? String(value).replace('T', ' ').substring(0, 16) : null;
}

/**
 * Staff accounts table. Self-protection: the signed-in admin cannot disable or delete their own account.
 * `statusLoadingId` is the id of the user whose enable/disable request is in flight.
 */
export default function StaffTable({
  users,
  loading,
  statusLoadingId,
  isSelf,
  onToggleStatus,
  onEditProfile,
  onEditRoles,
  onResetPassword,
  onUnlock,
  unlockLoadingId,
  onDelete,
}) {
  return (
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
            const self = isSelf(user);
            const selfDisable = self && user.enabled;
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
                    {user.locked && (
                      <Badge tone="danger" title="Too many failed sign-ins; cannot sign in until unlocked">LOCKED OUT</Badge>
                    )}
                  </div>
                </TD>
                <TD className="hidden 2xl:table-cell text-xs text-muted whitespace-nowrap tabular">{formatDateTime(user.lastLoginAt) || '—'}</TD>
                <TD align="right">
                  <div className="flex items-center justify-end gap-1.5 whitespace-nowrap">
                    <Button
                      size="xs"
                      variant={user.enabled ? 'danger-soft' : 'soft'}
                      loading={statusLoadingId === user.id}
                      disabled={selfDisable}
                      title={selfDisable ? 'You cannot disable your own account' : undefined}
                      onClick={() => onToggleStatus(user)}
                    >
                      {user.enabled ? 'Disable' : 'Enable'}
                    </Button>
                    <IconButton size="sm" variant="secondary" icon={UserCog} label="Edit profile" onClick={() => onEditProfile(user)} />
                    <IconButton size="sm" variant="secondary" icon={Shield} label="Edit Roles" onClick={() => onEditRoles(user)} />
                    <IconButton size="sm" variant="secondary" icon={KeyRound} label="Reset Password" onClick={() => onResetPassword(user)} />
                    {user.locked && (
                      <IconButton
                        size="sm"
                        variant="soft"
                        icon={LockOpen}
                        label={`Unlock ${user.username}`}
                        title="Clear the sign-in lockout; the password is unchanged"
                        loading={unlockLoadingId === user.id}
                        onClick={() => onUnlock(user)}
                      />
                    )}
                    <IconButton
                      size="sm"
                      variant="danger-soft"
                      icon={Trash2}
                      label="Delete user"
                      disabled={self}
                      title={self ? 'You cannot delete your own account' : 'Delete user'}
                      onClick={() => onDelete(user)}
                    />
                  </div>
                </TD>
              </TR>
            );
          })
        )}
      </TBody>
    </Table>
  );
}
