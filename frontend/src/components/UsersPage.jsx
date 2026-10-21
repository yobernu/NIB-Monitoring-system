import React, { useState, useEffect } from 'react';
import { Users, UserPlus, Shield, ShieldCheck, PlusCircle, CheckCircle2, XCircle, Key, Lock, Mail, Building, RefreshCw, Check, Sparkles, X } from 'lucide-react';
import { usersApi, rolesApi } from '../api/client';

export default function UsersPage() {
  const [users, setUsers] = useState([]);
  const [availableRoles, setAvailableRoles] = useState([]);
  const [availablePermissions, setAvailablePermissions] = useState([]);
  const [loading, setLoading] = useState(false);
  const [actionLoading, setActionLoading] = useState(null);

  // Add User Modal State
  const [isAddModalOpen, setIsAddModalOpen] = useState(false);
  const [newUser, setNewUser] = useState({
    username: '',
    password: '',
    fullName: '',
    email: '',
    department: 'Operations & IT',
    roles: ['ROLE_OPERATOR']
  });
  const [addError, setAddError] = useState(null);

  // Edit Roles Modal State
  const [editingUser, setEditingUser] = useState(null);
  const [selectedRoles, setSelectedRoles] = useState([]);

  // Create New Role Modal State
  const [isRoleModalOpen, setIsRoleModalOpen] = useState(false);
  const [newRole, setNewRole] = useState({
    name: '',
    description: '',
    permissions: ['LOGS_VIEW']
  });
  const [roleError, setRoleError] = useState(null);

  const loadData = async () => {
    setLoading(true);
    try {
      const [uRes, rRes, pRes] = await Promise.all([
        usersApi.getUsers(),
        rolesApi.getRoles(),
        rolesApi.getPermissions().catch(() => ({ data: [] }))
      ]);
      setUsers(uRes.data || []);
      setAvailableRoles(rRes.data || []);
      
      const defaultPerms = [
        { name: 'LOGS_VIEW', description: 'View server logs and transaction records' },
        { name: 'LOGS_EXPORT', description: 'Export log datasets to CSV/JSON format' },
        { name: 'SERVERS_MANAGE', description: 'Manage server nodes, view telemetry, inspect health' },
        { name: 'PII_DECRYPT', description: 'Unmask and inspect sensitive customer PII' },
        { name: 'ALERTS_MANAGE', description: 'Manage, acknowledge, and resolve security alerts' },
        { name: 'CHAT_ACCESS', description: 'Access conversational AI chatbot assistant' }
      ];
      setAvailablePermissions(pRes.data && pRes.data.length > 0 ? pRes.data : defaultPerms);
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
      await loadData();
    } catch (err) {
      alert('Failed to update status: ' + (err.response?.data?.message || err.message));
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
      setEditingUser(null);
      await loadData();
    } catch (err) {
      alert('Failed to update roles: ' + (err.response?.data?.message || err.message));
    } finally {
      setActionLoading(null);
    }
  };

  const handleCreateUser = async (e) => {
    e.preventDefault();
    setAddError(null);
    setActionLoading('create_user');
    try {
      await usersApi.createUser(newUser);
      setIsAddModalOpen(false);
      setNewUser({
        username: '',
        password: '',
        fullName: '',
        email: '',
        department: 'Operations & IT',
        roles: ['ROLE_OPERATOR']
      });
      await loadData();
    } catch (err) {
      setAddError(err.response?.data?.error || err.message);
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
      setIsRoleModalOpen(false);
      setNewRole({
        name: '',
        description: '',
        permissions: ['LOGS_VIEW']
      });
      await loadData();
    } catch (err) {
      setRoleError(err.response?.data?.error || err.message);
    } finally {
      setActionLoading(null);
    }
  };

  const getRoleBadge = (roleName) => {
    switch (roleName) {
      case 'ROLE_ADMIN':
        return <span key={roleName} className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-[#D4AF37]/20 text-[#FDE047] border border-[#D4AF37]/40 shadow-[0_0_8px_rgba(212,175,55,0.3)]">ADMIN</span>;
      case 'ROLE_OPERATOR':
        return <span key={roleName} className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-sky-500/15 text-sky-300 border border-sky-500/30">OPERATOR</span>;
      case 'ROLE_AUDITOR':
        return <span key={roleName} className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">AUDITOR</span>;
      case 'ROLE_SUPPORT':
        return <span key={roleName} className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-purple-500/15 text-purple-300 border border-purple-500/30">SUPPORT</span>;
      default:
        return (
          <span key={roleName} className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-[#120E0D] text-stone-300 border border-[#D4AF37]/20">
            {roleName.replace('ROLE_', '')}
          </span>
        );
    }
  };

  const activeCount = users.filter(u => u.enabled).length;

  return (
    <div className="space-y-6">
      
      {/* Top Banner & Actions */}
      <div className="rounded-2xl luxury-glass p-6 hover:-translate-y-1 transition-all relative overflow-hidden honeycomb-card">
        
        {/* Subtle decorative gold top accent */}
        <div className="absolute top-0 left-0 right-0 h-1 bg-gradient-to-r from-transparent via-[#FDE047] to-transparent shadow-[0_0_12px_rgba(212,175,55,0.8)]" />

        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-center space-x-3.5">
            <div className="p-3 rounded-2xl bg-[#D4AF37]/15 text-[#FDE047] border border-[#D4AF37]/30 shadow-[0_0_15px_rgba(212,175,55,0.25)]">
              <Users className="w-7 h-7 text-[#FDE047]" />
            </div>
            <div>
              <h1 className="text-xl font-black text-white flex items-center space-x-2">
                <span>Staff User Management & Dynamic RBAC</span>
              </h1>
              <p className="text-xs text-[#A89F9E] mt-0.5">
                Manage Nib Bank personnel credentials, active login states, and custom dynamic roles.
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            <button
              onClick={loadData}
              title="Refresh users"
              className="p-2 rounded-full bg-[#120E0D] border border-[#D4AF37]/30 text-[#FDE047] hover:border-[#D4AF37] transition-colors shadow-sm cursor-pointer"
            >
              <RefreshCw className="w-4 h-4" />
            </button>

            {/* Create New Role Button */}
            <button
              onClick={() => setIsRoleModalOpen(true)}
              className="flex items-center space-x-1.5 px-4 py-2 rounded-full bg-[#120E0D] hover:bg-[#1A1210] text-stone-200 hover:text-white font-bold text-xs border border-[#D4AF37]/30 shadow-sm transition-all cursor-pointer"
            >
              <PlusCircle className="w-4 h-4 text-[#FDE047]" />
              <span>Create New Role</span>
            </button>

            {/* Add Staff Account Button */}
            <button
              onClick={() => setIsAddModalOpen(true)}
              className="flex items-center space-x-2 px-5 py-2 rounded-full btn-gold-gradient text-xs font-black shadow-md transition-all transform hover:-translate-y-0.5 cursor-pointer"
            >
              <UserPlus className="w-4 h-4 text-[#0D0A09]" />
              <span>Add Staff Account</span>
            </button>
          </div>
        </div>
      </div>

      {/* Users Summary Cards */}
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3.5">
        <div className="rounded-2xl luxury-glass p-4 hover:-translate-y-1 transition-all honeycomb-card">
          <span className="text-[11px] uppercase font-bold text-[#A89F9E]">Total Accounts</span>
          <div className="text-2xl font-black text-white mt-1">{users.length}</div>
        </div>
        <div className="rounded-2xl luxury-glass p-4 hover:-translate-y-1 transition-all honeycomb-card">
          <span className="text-[11px] uppercase font-bold text-[#A89F9E]">Active Logins</span>
          <div className="text-2xl font-black text-emerald-400 mt-1">{activeCount}</div>
        </div>
        <div className="rounded-2xl luxury-glass p-4 hover:-translate-y-1 transition-all honeycomb-card">
          <span className="text-[11px] uppercase font-bold text-[#A89F9E]">Disabled Logins</span>
          <div className="text-2xl font-black text-rose-400 mt-1">{users.length - activeCount}</div>
        </div>
        <div className="rounded-2xl luxury-glass p-4 hover:-translate-y-1 transition-all honeycomb-card">
          <span className="text-[11px] uppercase font-bold text-[#A89F9E]">Dynamic Roles</span>
          <div className="text-2xl font-black text-[#FDE047] mt-1">{availableRoles.length}</div>
        </div>
      </div>

      {/* Main Users Table */}
      <div className="rounded-2xl luxury-glass overflow-hidden shadow-2xl honeycomb-card">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs text-stone-200">
            <thead className="bg-[#120E0D]/90 text-[#A89F9E] uppercase text-[10px] tracking-wider border-b border-[#D4AF37]/20">
              <tr>
                <th className="py-3.5 px-4 font-bold">Staff Member</th>
                <th className="py-3.5 px-3 font-bold">Username</th>
                <th className="py-3.5 px-3 font-bold">Department</th>
                <th className="py-3.5 px-3 font-bold">Assigned Roles</th>
                <th className="py-3.5 px-3 font-bold text-center">Status</th>
                <th className="py-3.5 px-4 font-bold text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#D4AF37]/10 font-sans">
              {loading ? (
                <tr>
                  <td colSpan="6" className="text-center py-12 text-[#A89F9E]">
                    <div className="flex items-center justify-center space-x-2">
                      <div className="w-5 h-5 border-2 border-[#D4AF37] border-t-transparent rounded-full animate-spin"></div>
                      <span className="font-semibold text-stone-200">Loading user directory...</span>
                    </div>
                  </td>
                </tr>
              ) : users.length === 0 ? (
                <tr>
                  <td colSpan="6" className="text-center py-12 text-[#A89F9E] font-medium">
                    No users registered in system.
                  </td>
                </tr>
              ) : (
                users.map((user) => {
                  const initials = user.fullName
                    ? user.fullName.split(' ').map(n => n[0]).join('').substring(0, 2).toUpperCase()
                    : user.username.substring(0, 2).toUpperCase();

                  return (
                    <tr key={user.id} className="hover:bg-[#D4AF37]/10 transition-colors">
                      {/* Name & Email */}
                      <td className="py-3.5 px-4">
                        <div className="flex items-center space-x-3">
                          <div className="w-8 h-8 rounded-full bg-gradient-to-br from-amber-400 via-yellow-500 to-amber-600 text-[#0D0A09] font-black text-xs flex items-center justify-center shadow-[0_0_10px_rgba(212,175,55,0.3)]">
                            {initials}
                          </div>
                          <div>
                            <div className="font-bold text-sm text-white">{user.fullName}</div>
                            <div className="text-[11px] text-[#A89F9E] font-mono">{user.email}</div>
                          </div>
                        </div>
                      </td>

                      {/* Username */}
                      <td className="py-3.5 px-3 font-mono font-bold text-[#FDE047]">
                        @{user.username}
                      </td>

                      {/* Department */}
                      <td className="py-3.5 px-3 text-stone-300 font-medium">
                        {user.department || 'General Operations'}
                      </td>

                      {/* Roles */}
                      <td className="py-3.5 px-3">
                        <div className="flex flex-wrap gap-1">
                          {user.roles && user.roles.map(r => getRoleBadge(r))}
                        </div>
                      </td>

                      {/* Status */}
                      <td className="py-3.5 px-3 text-center whitespace-nowrap">
                        {user.enabled ? (
                          <span className="inline-flex items-center px-2.5 py-0.5 rounded-full text-[10px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30 shadow-[0_0_8px_rgba(16,185,129,0.25)]">
                            <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 mr-1.5 animate-pulse"></span>
                            ACTIVE
                          </span>
                        ) : (
                          <span className="inline-flex items-center px-2.5 py-0.5 rounded-full text-[10px] font-bold bg-rose-500/15 text-rose-300 border border-rose-500/30">
                            <span className="w-1.5 h-1.5 rounded-full bg-rose-500 mr-1.5"></span>
                            DISABLED
                          </span>
                        )}
                      </td>

                      {/* Actions */}
                      <td className="py-3.5 px-4 text-right whitespace-nowrap">
                        <div className="flex items-center justify-end space-x-2">
                          {/* Toggle Active status */}
                          <button
                            onClick={() => handleToggleStatus(user)}
                            disabled={actionLoading === 'status_' + user.id}
                            className={`px-3 py-1 rounded-full text-xs font-semibold border transition-all cursor-pointer ${
                              user.enabled
                                ? 'bg-rose-500/20 text-rose-300 border-rose-500/40 hover:bg-rose-500/30'
                                : 'bg-emerald-500/20 text-emerald-300 border-emerald-500/40 hover:bg-emerald-500/30'
                            }`}
                          >
                            {actionLoading === 'status_' + user.id
                              ? 'Saving...'
                              : user.enabled ? 'Disable' : 'Enable'}
                          </button>

                          {/* Edit Roles */}
                          <button
                            onClick={() => handleOpenEditRoles(user)}
                            className="px-3 py-1 rounded-full bg-[#120E0D] hover:bg-[#1A1210] text-stone-200 hover:text-white border border-[#D4AF37]/30 text-xs font-semibold transition-all flex items-center space-x-1 shadow-sm cursor-pointer"
                            title="Edit assigned roles"
                          >
                            <Shield className="w-3 h-3 text-[#FDE047]" />
                            <span>Edit Roles</span>
                          </button>
                        </div>
                      </td>

                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* Edit Roles Modal */}
      {editingUser && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-md animate-fadeIn">
          <div className="rounded-3xl luxury-glass border border-[#D4AF37]/40 w-full max-w-md p-6 shadow-2xl honeycomb-card">
            <div className="flex items-center space-x-2 mb-2">
              <ShieldCheck className="w-5 h-5 text-[#FDE047]" />
              <h3 className="font-bold text-base text-white">
                Modify Roles: {editingUser.fullName}
              </h3>
            </div>
            <p className="text-xs text-[#A89F9E] mb-4">
              Select dynamic RBAC roles assigned to @{editingUser.username}.
            </p>

            <div className="space-y-2 mb-5 max-h-60 overflow-y-auto pr-1">
              {availableRoles.map((r) => {
                const rName = r.name;
                const isSelected = selectedRoles.includes(rName);
                return (
                  <label
                    key={rName}
                    className={`flex items-center justify-between p-3 rounded-xl border cursor-pointer transition-all ${
                      isSelected
                        ? 'bg-[#D4AF37]/15 border-[#D4AF37] text-white shadow-sm'
                        : 'bg-[#120E0D] border-[#D4AF37]/20 text-[#A89F9E] hover:border-[#D4AF37]/40'
                    }`}
                  >
                    <div className="flex items-center space-x-3">
                      <input
                        type="checkbox"
                        checked={isSelected}
                        onChange={(e) => {
                          if (e.target.checked) {
                            setSelectedRoles([...selectedRoles, rName]);
                          } else {
                            setSelectedRoles(selectedRoles.filter(item => item !== rName));
                          }
                        }}
                        className="rounded border-[#D4AF37]/30 text-[#D4AF37] focus:ring-0"
                      />
                      <div>
                        <div className="font-bold text-xs text-white">{rName}</div>
                        {r.description && (
                          <div className="text-[10px] text-[#A89F9E]">{r.description}</div>
                        )}
                      </div>
                    </div>
                    {getRoleBadge(rName)}
                  </label>
                );
              })}
            </div>

            <div className="flex justify-end space-x-2 pt-2 border-t border-[#D4AF37]/20">
              <button
                onClick={() => setEditingUser(null)}
                className="px-4 py-2 rounded-full bg-[#1A1210] hover:bg-[#120E0D] border border-[#D4AF37]/20 text-stone-300 text-xs font-bold transition-colors cursor-pointer"
              >
                Cancel
              </button>
              <button
                onClick={handleSaveRoles}
                disabled={actionLoading === 'save_roles'}
                className="px-5 py-2 rounded-full btn-gold-gradient text-xs font-black transition-all shadow-md cursor-pointer"
              >
                {actionLoading === 'save_roles' ? 'Saving...' : 'Save Role Assignment'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Create New Dynamic Role Modal */}
      {isRoleModalOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-md animate-fadeIn">
          <div className="rounded-3xl luxury-glass border border-[#D4AF37]/40 w-full max-w-lg p-6 shadow-2xl honeycomb-card">
            <div className="flex items-center justify-between mb-4 pb-3 border-b border-[#D4AF37]/20">
              <div className="flex items-center space-x-2">
                <PlusCircle className="w-5 h-5 text-[#FDE047]" />
                <h3 className="font-bold text-base text-white">Create Custom Dynamic Role</h3>
              </div>
              <button
                onClick={() => setIsRoleModalOpen(false)}
                className="text-[#A89F9E] hover:text-white cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            {roleError && (
              <div className="mb-4 p-3 rounded-xl bg-rose-500/15 border border-rose-500/30 text-rose-300 text-xs font-medium">
                {roleError}
              </div>
            )}

            <form onSubmit={handleCreateRole} className="space-y-3.5 text-xs">
              <div>
                <label className="block text-stone-200 font-bold mb-1">
                  Role Name:
                </label>
                <input
                  type="text"
                  required
                  placeholder="e.g. ROLE_SUPERVISOR"
                  value={newRole.name}
                  onChange={(e) => setNewRole({ ...newRole, name: e.target.value })}
                  className="w-full bg-[#120E0D] border border-[#D4AF37]/30 rounded-xl p-2.5 text-white outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 uppercase font-mono transition-all placeholder-[#A89F9E]/50"
                />
                <span className="text-[10px] text-[#A89F9E] mt-0.5 block">
                  The "ROLE_" prefix will be automatically attached if not specified.
                </span>
              </div>

              <div>
                <label className="block text-stone-200 font-bold mb-1">Role Description:</label>
                <input
                  type="text"
                  placeholder="e.g. Senior supervisor with review and export access"
                  value={newRole.description}
                  onChange={(e) => setNewRole({ ...newRole, description: e.target.value })}
                  className="w-full bg-[#120E0D] border border-[#D4AF37]/30 rounded-xl p-2.5 text-white outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all placeholder-[#A89F9E]/50"
                />
              </div>

              <div>
                <label className="block text-stone-200 font-bold mb-1.5">
                  Select Granular Permissions:
                </label>
                <div className="space-y-2 max-h-48 overflow-y-auto pr-1">
                  {availablePermissions.map((perm) => {
                    const checked = newRole.permissions.includes(perm.name);
                    return (
                      <label
                        key={perm.name}
                        className={`flex items-start space-x-2.5 p-2.5 rounded-xl border cursor-pointer transition-all ${
                          checked
                            ? 'bg-[#D4AF37]/15 border-[#D4AF37] text-white shadow-sm'
                            : 'bg-[#120E0D] border-[#D4AF37]/20 text-[#A89F9E] hover:border-[#D4AF37]/40'
                        }`}
                      >
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={(e) => {
                            if (e.target.checked) {
                              setNewRole({ ...newRole, permissions: [...newRole.permissions, perm.name] });
                            } else {
                              setNewRole({ ...newRole, permissions: newRole.permissions.filter(p => p !== perm.name) });
                            }
                          }}
                          className="rounded text-[#D4AF37] border-[#D4AF37]/30 mt-0.5"
                        />
                        <div>
                          <div className="font-bold text-xs text-white">{perm.name}</div>
                          <div className="text-[10px] text-[#A89F9E]">{perm.description}</div>
                        </div>
                      </label>
                    );
                  })}
                </div>
              </div>

              <div className="flex justify-end space-x-2 pt-3 border-t border-[#D4AF37]/20">
                <button
                  type="button"
                  onClick={() => setIsRoleModalOpen(false)}
                  className="px-4 py-2 rounded-full bg-[#1A1210] hover:bg-[#120E0D] border border-[#D4AF37]/20 text-stone-300 text-xs font-bold transition-colors cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={actionLoading === 'create_role'}
                  className="px-5 py-2 rounded-full btn-gold-gradient text-xs font-black shadow-md transition-all flex items-center space-x-1.5 cursor-pointer"
                >
                  <PlusCircle className="w-4 h-4 text-[#0D0A09]" />
                  <span>{actionLoading === 'create_role' ? 'Saving...' : 'Create Role'}</span>
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Add Staff User Modal */}
      {isAddModalOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-md animate-fadeIn">
          <div className="rounded-3xl luxury-glass border border-[#D4AF37]/40 w-full max-w-lg p-6 shadow-2xl honeycomb-card">
            <div className="flex items-center justify-between mb-4 pb-3 border-b border-[#D4AF37]/20">
              <div className="flex items-center space-x-2">
                <UserPlus className="w-5 h-5 text-[#FDE047]" />
                <h3 className="font-bold text-base text-white">Create Staff User Account</h3>
              </div>
              <button
                onClick={() => setIsAddModalOpen(false)}
                className="text-[#A89F9E] hover:text-white cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            {addError && (
              <div className="mb-4 p-3 rounded-xl bg-rose-500/15 border border-rose-500/30 text-rose-300 text-xs font-medium">
                {addError}
              </div>
            )}

            <form onSubmit={handleCreateUser} className="space-y-3.5 text-xs">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="block text-stone-200 font-bold mb-1">Full Name:</label>
                  <input
                    type="text"
                    required
                    placeholder="e.g. Abebe Bikila"
                    value={newUser.fullName}
                    onChange={(e) => setNewUser({ ...newUser, fullName: e.target.value })}
                    className="w-full bg-[#120E0D] border border-[#D4AF37]/30 rounded-xl p-2.5 text-white outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all placeholder-[#A89F9E]/50"
                  />
                </div>

                <div>
                  <label className="block text-stone-200 font-bold mb-1">Username:</label>
                  <input
                    type="text"
                    required
                    placeholder="e.g. abebe"
                    value={newUser.username}
                    onChange={(e) => setNewUser({ ...newUser, username: e.target.value })}
                    className="w-full bg-[#120E0D] border border-[#D4AF37]/30 rounded-xl p-2.5 text-white outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all placeholder-[#A89F9E]/50"
                  />
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="block text-stone-200 font-bold mb-1">Email Address:</label>
                  <input
                    type="email"
                    required
                    placeholder="e.g. abebe@nibbank.et"
                    value={newUser.email}
                    onChange={(e) => setNewUser({ ...newUser, email: e.target.value })}
                    className="w-full bg-[#120E0D] border border-[#D4AF37]/30 rounded-xl p-2.5 text-white outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all placeholder-[#A89F9E]/50"
                  />
                </div>

                <div>
                  <label className="block text-stone-200 font-bold mb-1">Password:</label>
                  <input
                    type="password"
                    required
                    placeholder="Temporary password"
                    value={newUser.password}
                    onChange={(e) => setNewUser({ ...newUser, password: e.target.value })}
                    className="w-full bg-[#120E0D] border border-[#D4AF37]/30 rounded-xl p-2.5 text-white outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all placeholder-[#A89F9E]/50"
                  />
                </div>
              </div>

              <div>
                <label className="block text-stone-200 font-bold mb-1">Department:</label>
                <input
                  type="text"
                  placeholder="e.g. Core Banking Operations"
                  value={newUser.department}
                  onChange={(e) => setNewUser({ ...newUser, department: e.target.value })}
                  className="w-full bg-[#120E0D] border border-[#D4AF37]/30 rounded-xl p-2.5 text-white outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all placeholder-[#A89F9E]/50"
                />
              </div>

              <div>
                <label className="block text-stone-200 font-bold mb-1.5">Assign Initial Roles:</label>
                <div className="grid grid-cols-2 gap-2 max-h-36 overflow-y-auto pr-1">
                  {availableRoles.map((r) => {
                    const rName = r.name;
                    const checked = newUser.roles.includes(rName);
                    return (
                      <label
                        key={rName}
                        className={`flex items-center space-x-2 p-2 rounded-xl border cursor-pointer transition-all ${
                          checked
                            ? 'bg-[#D4AF37]/15 border-[#D4AF37] text-white shadow-sm'
                            : 'bg-[#120E0D] border-[#D4AF37]/20 text-[#A89F9E] hover:border-[#D4AF37]/40'
                        }`}
                      >
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={(e) => {
                            if (e.target.checked) {
                              setNewUser({ ...newUser, roles: [...newUser.roles, rName] });
                            } else {
                              setNewUser({ ...newUser, roles: newUser.roles.filter(item => item !== rName) });
                            }
                          }}
                          className="rounded text-[#D4AF37] border-[#D4AF37]/30"
                        />
                        <span className="font-semibold text-[11px] truncate text-white">{rName}</span>
                      </label>
                    );
                  })}
                </div>
              </div>

              <div className="flex justify-end space-x-2 pt-3 border-t border-[#D4AF37]/20">
                <button
                  type="button"
                  onClick={() => setIsAddModalOpen(false)}
                  className="px-4 py-2 rounded-full bg-[#1A1210] hover:bg-[#120E0D] border border-[#D4AF37]/20 text-stone-300 text-xs font-bold transition-colors cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={actionLoading === 'create_user'}
                  className="px-5 py-2 rounded-full btn-gold-gradient text-xs font-black shadow-md transition-all cursor-pointer"
                >
                  {actionLoading === 'create_user' ? 'Creating...' : 'Create Account'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

    </div>
  );
}
