import React, { useState } from 'react';
import { PlusCircle } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Input } from '../ui';
import { rolesApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import CheckCard, { FormError } from './CheckCard';

const EMPTY_ROLE = Object.freeze({ name: '', description: '', permissions: ['LOGS_VIEW'] });

/** Define a custom role and the permissions it grants (ROLE_ADMIN). */
export default function CreateRoleModal({ permissions, onClose, onCreated }) {
  const toast = useToast();
  const [role, setRole] = useState({ ...EMPTY_ROLE });
  const [error, setError] = useState(null);
  const [saving, setSaving] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    setError(null);
    setSaving(true);
    try {
      await rolesApi.createRole(role);
      toast.success('Role created.');
      onClose();
      await onCreated?.();
    } catch (err) {
      setError(getErrorMessage(err, 'Role could not be created.'));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title="Create role"
      description="Define a custom role and the permissions it grants."
      onClose={onClose}
      maxWidth="max-w-lg"
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
          <PlusCircle className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={submit} className="space-y-4">
        <FormError>{error}</FormError>
        <Field label="Role name" required hint="The ROLE_ prefix is added automatically if omitted.">
          {(id) => (
            <Input
              id={id}
              type="text"
              required
              maxLength={50}
              placeholder="e.g. ROLE_SUPERVISOR"
              value={role.name}
              onChange={(e) => setRole({ ...role, name: e.target.value })}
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
              value={role.description}
              onChange={(e) => setRole({ ...role, description: e.target.value })}
            />
          )}
        </Field>
        <fieldset>
          <legend className="text-sm font-medium text-fg mb-2">Permissions</legend>
          <div className="space-y-2 max-h-56 overflow-y-auto scroll-thin pr-1">
            {permissions.map((perm) => (
              <CheckCard
                key={perm.name}
                checked={role.permissions.includes(perm.name)}
                onChange={(checked) =>
                  setRole({
                    ...role,
                    permissions: checked ? [...role.permissions, perm.name] : role.permissions.filter((p) => p !== perm.name),
                  })
                }
                title={perm.name}
                description={perm.description}
              />
            ))}
          </div>
        </fieldset>
        <div className="flex flex-wrap justify-end gap-2 pt-4 border-t border-line">
          <Button variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" icon={PlusCircle} loading={saving}>
            Create Role
          </Button>
        </div>
      </form>
    </Modal>
  );
}
