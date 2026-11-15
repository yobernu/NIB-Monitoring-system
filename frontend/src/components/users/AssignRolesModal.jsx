import React, { useState } from 'react';
import { ShieldCheck } from 'lucide-react';
import Modal from '../Modal';
import { Button } from '../ui';
import { usersApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import CheckCard from './CheckCard';
import RoleBadge from './RoleBadge';

/** Assign roles to one staff account. Changes apply to active sessions immediately (authorities are re-loaded per request). */
export default function AssignRolesModal({ user, roles, onClose, onSaved }) {
  const toast = useToast();
  const [selected, setSelected] = useState(user.roles || []);
  const [saving, setSaving] = useState(false);

  const save = async () => {
    setSaving(true);
    try {
      await usersApi.updateRoles(user.id, selected);
      toast.success(`Roles updated for @${user.username}.`);
      onClose();
      await onSaved?.();
    } catch (err) {
      toast.error('Failed to update roles: ' + getErrorMessage(err));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title={`Edit roles · ${user.fullName || user.username}`}
      description={`Select the roles assigned to @${user.username}. Changes apply immediately to active sessions.`}
      onClose={onClose}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
          <ShieldCheck className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <div className="space-y-2 max-h-72 overflow-y-auto scroll-thin pr-1">
        {roles.map((r) => {
          const rName = r.name;
          return (
            <CheckCard
              key={rName}
              checked={selected.includes(rName)}
              onChange={(checked) => setSelected((cur) => (checked ? [...cur, rName] : cur.filter((item) => item !== rName)))}
              title={rName}
              description={r.description}
              aside={<RoleBadge role={rName} />}
            />
          );
        })}
      </div>
      <div className="flex flex-wrap justify-end gap-2 pt-4 mt-4 border-t border-line">
        <Button variant="secondary" onClick={onClose}>
          Cancel
        </Button>
        <Button onClick={save} loading={saving}>
          Save Role Assignment
        </Button>
      </div>
    </Modal>
  );
}
