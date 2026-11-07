import React, { useState } from 'react';
import { Lock, ShieldCheck, Trash2 } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Textarea } from '../ui';
import { rolesApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import CheckCard, { FormError } from './CheckCard';

const permissionName = (p) => (typeof p === 'string' ? p : p?.name);

/**
 * Edit a role's description and permissions (ROLE_ADMIN only). ROLE_ADMIN's permission set is locked so an
 * administrator can never strip the platform of full access (the backend enforces the same rule).
 */
export function EditRoleModal({ role, permissions = [], onClose, onSaved }) {
  const toast = useToast();
  const locked = role.name === 'ROLE_ADMIN';
  const [description, setDescription] = useState(role.description || '');
  const [selected, setSelected] = useState(() => (role.permissions || []).map(permissionName).filter(Boolean));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(null);

  const toggle = (name, checked) => setSelected((list) => (checked ? [...new Set([...list, name])] : list.filter((p) => p !== name)));

  const submit = async (e) => {
    e.preventDefault();
    if (selected.length === 0) {
      setError('Select at least one permission.');
      return;
    }
    setSaving(true);
    setError(null);
    try {
      await rolesApi.updateRole(role.id, { description: description.trim(), permissions: selected });
      toast.success(`Role ${role.name} updated.`);
      onSaved?.();
      onClose?.();
    } catch (err) {
      setError(getErrorMessage(err, 'Role could not be updated.'));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title={`Edit role · ${role.name}`}
      description="Permission changes apply to every user holding this role on their next request."
      onClose={saving ? undefined : onClose}
      dismissible={!saving}
      maxWidth="max-w-lg"
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
          <ShieldCheck className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={submit} className="space-y-4">
        <FormError>{error}</FormError>
        <Field label="Description">
          {(id) => <Textarea id={id} value={description} onChange={(e) => setDescription(e.target.value)} maxLength={255} rows={2} />}
        </Field>
        <fieldset className="space-y-2">
          <legend className="text-sm font-medium text-fg mb-2">Permissions</legend>
          {locked && (
            <p className="flex items-start gap-2 rounded-xl border border-line bg-surface-2 px-3 py-2 text-xs text-muted">
              <Lock className="w-3.5 h-3.5 mt-0.5 shrink-0" aria-hidden="true" />
              The administrator role always holds every permission so the platform can never be locked out. Only its description can be changed.
            </p>
          )}
          <div className="space-y-2 max-h-72 overflow-y-auto scroll-thin pr-1">
            {permissions.map((p) => {
              const name = permissionName(p);
              if (!name) return null;
              return (
                <CheckCard
                  key={name}
                  checked={selected.includes(name)}
                  onChange={(checked) => toggle(name, checked)}
                  title={name}
                  description={typeof p === 'object' ? p.description : null}
                  disabled={locked}
                />
              );
            })}
          </div>
        </fieldset>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={saving}>Cancel</Button>
          <Button type="submit" loading={saving}>Save role</Button>
        </div>
      </form>
    </Modal>
  );
}

/** Delete a custom role. Built-in roles never reach this dialog; a role still assigned to users is refused (409). */
export function DeleteRoleModal({ role, onClose, onDeleted }) {
  const toast = useToast();
  const [deleting, setDeleting] = useState(false);
  const [error, setError] = useState(null);

  const confirm = async () => {
    setDeleting(true);
    setError(null);
    try {
      await rolesApi.deleteRole(role.id);
      toast.success(`Role ${role.name} deleted.`);
      onDeleted?.();
      onClose?.();
    } catch (err) {
      setError(getErrorMessage(err, 'Role could not be deleted.'));
    } finally {
      setDeleting(false);
    }
  };

  return (
    <Modal
      title={`Delete role · ${role.name}`}
      onClose={deleting ? undefined : onClose}
      dismissible={!deleting}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-danger-soft text-danger shrink-0">
          <Trash2 className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <div className="space-y-4">
        <FormError>{error}</FormError>
        <p className="text-sm text-fg">
          Delete the custom role <span className="font-mono font-semibold">{role.name}</span>? Roles still assigned to staff cannot be deleted —
          reassign those users first.
        </p>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={deleting}>Cancel</Button>
          <Button variant="danger" icon={Trash2} onClick={confirm} loading={deleting}>Delete role</Button>
        </div>
      </div>
    </Modal>
  );
}
