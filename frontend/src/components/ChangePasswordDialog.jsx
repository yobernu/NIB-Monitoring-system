import React, { useId, useState } from 'react';
import { Eye, EyeOff, KeyRound, LogOut, ShieldAlert } from 'lucide-react';
import Modal from './Modal';
import PasswordChecklist from './PasswordChecklist';
import { Button, Field, IconButton, Input } from './ui';
import { authApi, getErrorMessage } from '../api/client';
import { evaluatePassword } from '../auth/passwordPolicy';

/**
 * Change-password dialog.
 *  - forced: shown after login when the account must change its password; cannot be dismissed, offers Logout.
 *  - voluntary: opened from the account menu; Esc / Cancel close it.
 * On success calls onChanged(authResponse) with the NEW token returned by PUT /api/auth/password.
 */
export default function ChangePasswordDialog({ username, forced = false, onChanged, onCancel, onLogout }) {
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [show, setShow] = useState(false);
  const [error, setError] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const rulesId = useId();

  const rules = evaluatePassword(newPassword, { username, currentPassword });
  const policyOk = rules.every((r) => r.ok);
  const confirmOk = confirmPassword.length > 0 && confirmPassword === newPassword;
  const mismatch = confirmPassword.length > 0 && !confirmOk;
  const canSubmit = currentPassword.length > 0 && policyOk && confirmOk && !submitting;

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!canSubmit) return;
    setError(null);
    setSubmitting(true);
    try {
      const res = await authApi.changePassword(currentPassword, newPassword);
      setCurrentPassword('');
      setNewPassword('');
      setConfirmPassword('');
      onChanged?.(res.data);
    } catch (err) {
      setError(getErrorMessage(err, 'Password could not be changed.'));
    } finally {
      setSubmitting(false);
    }
  };

  const type = show ? 'text' : 'password';
  const HeaderIcon = forced ? ShieldAlert : KeyRound;

  return (
    <Modal
      title={forced ? 'Password change required' : 'Change password'}
      description={
        forced
          ? 'For security, you must set a new password before you can access the monitoring console.'
          : 'Choose a strong password you do not use anywhere else.'
      }
      dismissible={!forced}
      onClose={forced ? undefined : onCancel}
      maxWidth="max-w-lg"
      icon={
        <span className={`inline-flex h-8 w-8 items-center justify-center rounded-lg shrink-0 ${forced ? 'bg-accent-soft text-accent-fg dark:text-accent' : 'bg-primary-soft text-primary'}`}>
          <HeaderIcon className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={handleSubmit} noValidate className="space-y-4">
        {error && (
          <div role="alert" className="rounded-xl border border-danger/25 bg-danger-soft px-3.5 py-2.5 text-sm text-danger">
            {error}
          </div>
        )}

        <Field label="Current password">
          {(id) => (
            <Input id={id} type={type} autoComplete="current-password" value={currentPassword} maxLength={128}
              onChange={(e) => setCurrentPassword(e.target.value)} required />
          )}
        </Field>

        <Field label="New password">
          {(id) => (
            <>
              <div className="relative">
                <Input id={id} type={type} autoComplete="new-password" value={newPassword} maxLength={128}
                  onChange={(e) => setNewPassword(e.target.value)} aria-describedby={rulesId} className="pr-11" required />
                <IconButton
                  icon={show ? EyeOff : Eye}
                  label={show ? 'Hide passwords' : 'Show passwords'}
                  aria-pressed={show}
                  size="sm"
                  onClick={() => setShow((s) => !s)}
                  className="absolute right-1 top-1/2 -translate-y-1/2"
                />
              </div>
              <PasswordChecklist rules={rules} id={rulesId} />
            </>
          )}
        </Field>

        <Field label="Confirm new password" error={mismatch ? 'Passwords do not match.' : null}>
          {(id) => (
            <Input id={id} type={type} autoComplete="new-password" value={confirmPassword} maxLength={128}
              onChange={(e) => setConfirmPassword(e.target.value)} required aria-invalid={mismatch} />
          )}
        </Field>

        <div className="flex flex-wrap items-center justify-between gap-2 pt-4 border-t border-line">
          {forced ? (
            <Button variant="danger-soft" icon={LogOut} onClick={onLogout}>
              Logout
            </Button>
          ) : (
            <Button variant="secondary" onClick={onCancel}>
              Cancel
            </Button>
          )}
          <Button type="submit" disabled={!canSubmit} loading={submitting}>
            Update password
          </Button>
        </div>
      </form>
    </Modal>
  );
}
