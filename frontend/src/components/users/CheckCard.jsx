import React from 'react';
import { cx } from '../ui';

/** Bordered checkbox card used for role and permission pickers. */
export default function CheckCard({ checked, onChange, title, description, aside = null, disabled = false }) {
  return (
    <label
      className={cx(
        'flex items-start gap-3 rounded-xl border p-3 transition-colors',
        disabled ? 'cursor-not-allowed opacity-70' : 'cursor-pointer',
        checked ? 'border-primary bg-primary-soft' : 'border-line hover:border-line-strong'
      )}
    >
      <input
        type="checkbox"
        checked={checked}
        disabled={disabled}
        onChange={(e) => onChange(e.target.checked)}
        className="mt-0.5 h-4 w-4 shrink-0 accent-primary cursor-pointer disabled:cursor-not-allowed"
      />
      <span className="min-w-0 flex-1">
        <span className="block text-sm font-medium text-fg break-words">{title}</span>
        {description && <span className="block text-xs text-muted mt-0.5">{description}</span>}
      </span>
      {aside}
    </label>
  );
}

/** Inline error banner for dialog forms (backend 400/409 messages). */
export function FormError({ children }) {
  if (!children) return null;
  return (
    <div role="alert" className="rounded-xl border border-danger/25 bg-danger-soft px-3.5 py-2.5 text-sm text-danger">
      {children}
    </div>
  );
}

/** Built-in roles seeded by the platform: they can be edited (except ROLE_ADMIN's permissions) but never deleted. */
export const BUILT_IN_ROLES = Object.freeze(['ROLE_ADMIN', 'ROLE_OPERATOR', 'ROLE_AUDITOR', 'ROLE_SUPPORT']);
