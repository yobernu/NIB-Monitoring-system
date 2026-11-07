import React, { useId, useState } from 'react';
import { KeyRound } from 'lucide-react';
import Modal from './Modal';
import PasswordChecklist from './PasswordChecklist';
import { Button, Field, Input } from './ui';
import { usersApi, getErrorMessage } from '../api/client';
import { evaluatePassword } from '../auth/passwordPolicy';

/**
 * Admin-initiated password reset (PUT /api/users/{id}/password).
 * The user is forced to change this temporary password at next login.
 */
export default function ResetPasswordModal({ user, onClose, onReset }) {
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const rulesId = useId();

  const rules = evaluatePassword(password, { username: user?.username });
  const mismatch = confirm.length > 0 && confirm !== password;
  const valid = rules.every((r) => r.ok) && confirm === password;

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!valid || submitting) return;
    setError(null);
    setSubmitting(true);
    try {
      await usersApi.resetPassword(user.id, password);
      setPassword('');
      setConfirm('');
      onReset?.(user);
    } catch (err) {
      setError(getErrorMessage(err, 'Password could not be reset.'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      title={`Reset password for @${user?.username}`}
      description="Set a temporary password. The staff member must change it at their next sign-in, and all of their active sessions are revoked."
      onClose={onClose}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
          <KeyRound className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={handleSubmit} noValidate className="space-y-4">
        {error && (
          <div role="alert" className="rounded-xl border border-danger/25 bg-danger-soft px-3.5 py-2.5 text-sm text-danger">
            {error}
          </div>
        )}
        <Field label="Temporary password">
          {(id) => (
            <>
              <Input
                id={id}
                type="password"
                autoComplete="new-password"
                maxLength={128}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                aria-describedby={rulesId}
              />
              <PasswordChecklist rules={rules} id={rulesId} />
            </>
          )}
        </Field>
        <Field label="Confirm temporary password" error={mismatch ? 'Passwords do not match.' : null}>
          {(id) => (
            <Input
              id={id}
              type="password"
              autoComplete="new-password"
              maxLength={128}
              value={confirm}
              onChange={(e) => setConfirm(e.target.value)}
              aria-invalid={mismatch}
            />
          )}
        </Field>
        <div className="flex flex-wrap justify-end gap-2 pt-4 border-t border-line">
          <Button variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" icon={KeyRound} disabled={!valid} loading={submitting}>
            Reset password
          </Button>
        </div>
      </form>
    </Modal>
  );
}
