import React from 'react';
import { CheckCircle2, Circle } from 'lucide-react';

/** Live password-policy checklist (rules from auth/passwordPolicy.evaluatePassword). */
export default function PasswordChecklist({ rules, id }) {
  return (
    <ul id={id} aria-label="Password requirements" className="mt-2 grid grid-cols-1 sm:grid-cols-2 gap-x-3 gap-y-1.5 text-xs">
      {rules.map((rule) => (
        <li
          key={rule.id}
          data-rule={rule.id}
          data-ok={rule.ok ? 'true' : 'false'}
          className={`flex items-center gap-1.5 ${rule.ok ? 'text-success' : 'text-muted'}`}
        >
          {rule.ok ? (
            <CheckCircle2 className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
          ) : (
            <Circle className="w-3.5 h-3.5 shrink-0 text-subtle" aria-hidden="true" />
          )}
          <span>{rule.label}</span>
          <span className="sr-only">{rule.ok ? '(met)' : '(not met)'}</span>
        </li>
      ))}
    </ul>
  );
}
