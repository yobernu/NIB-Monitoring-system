import React from 'react';
import { Pencil, ShieldCheck, Trash2 } from 'lucide-react';
import { Badge, Button, EmptyState } from '../ui';
import { BUILT_IN_ROLES } from './CheckCard';

/** Role cards: member count, description, permissions, edit / delete (built-in roles cannot be deleted). */
export default function RolesPanel({ roles, usersWithRole, onEdit, onDelete }) {
  if (roles.length === 0) {
    return <EmptyState icon={ShieldCheck} title="No roles defined." />;
  }
  return (
    <ul className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
      {roles.map((r) => {
        const members = usersWithRole(r.name);
        const builtIn = BUILT_IN_ROLES.includes(r.name);
        return (
          <li key={r.name} className="rounded-xl border border-line p-4">
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0">
                <p className="font-semibold text-fg break-words">{r.name.replace(/^ROLE_/, '')}</p>
                <p className="text-xs text-muted font-mono">{r.name}</p>
              </div>
              <Badge tone="neutral">
                {members} {members === 1 ? 'user' : 'users'}
              </Badge>
            </div>
            {r.description && <p className="text-sm text-muted mt-2">{r.description}</p>}
            <div className="mt-3 flex items-center gap-2">
              <Button
                size="xs"
                variant="secondary"
                icon={Pencil}
                aria-label={`Edit role ${r.name}`}
                disabled={!onEdit}
                title={onEdit ? undefined : 'The permission catalogue is not loaded; refresh first.'}
                onClick={() => onEdit?.(r)}
              >
                Edit
              </Button>
              <Button
                size="xs"
                variant="danger-soft"
                icon={Trash2}
                aria-label={`Delete role ${r.name}`}
                disabled={builtIn}
                title={builtIn ? 'Built-in roles cannot be deleted' : undefined}
                onClick={() => onDelete(r)}
              >
                Delete
              </Button>
            </div>
            <div className="mt-3 flex flex-wrap gap-1.5" role="group" aria-label={`Permissions of ${r.name}`}>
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
        );
      })}
    </ul>
  );
}
