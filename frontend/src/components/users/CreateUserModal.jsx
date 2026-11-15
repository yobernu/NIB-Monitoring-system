import React, { useId, useState } from 'react';
import { UserPlus } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Input } from '../ui';
import { usersApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import { evaluatePassword, USERNAME_PATTERN } from '../../auth/passwordPolicy';
import PasswordChecklist from '../PasswordChecklist';
import CheckCard, { FormError } from './CheckCard';

const EMPTY_USER = Object.freeze({
  username: '',
  password: '',
  fullName: '',
  email: '',
  department: 'Operations & IT',
  roles: ['ROLE_OPERATOR'],
});

/** Create a staff account with a temporary password (validated against the bank password policy). */
export default function CreateUserModal({ roles, onClose, onCreated }) {
  const toast = useToast();
  const [user, setUser] = useState({ ...EMPTY_USER });
  const [error, setError] = useState(null);
  const [saving, setSaving] = useState(false);
  const passwordRulesId = useId();

  const passwordRules = evaluatePassword(user.password, { username: user.username });
  const passwordOk = passwordRules.every((r) => r.ok);

  const submit = async (e) => {
    e.preventDefault();
    setError(null);
    const username = user.username.trim();
    if (!USERNAME_PATTERN.test(username)) {
      setError('Username must be 3–50 characters: letters, digits, dot, underscore or hyphen.');
      return;
    }
    if (!passwordOk) {
      setError('The temporary password does not meet the password policy.');
      return;
    }
    setSaving(true);
    try {
      await usersApi.createUser({ ...user, username, fullName: user.fullName.trim(), email: user.email.trim() });
      toast.success(`Staff account @${username} created. The user must change the password at first sign-in.`);
      onClose();
      await onCreated?.();
    } catch (err) {
      setError(getErrorMessage(err, 'Account could not be created.'));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title="Create staff account"
      description="The staff member must change this temporary password at first sign-in."
      onClose={onClose}
      maxWidth="max-w-xl"
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
          <UserPlus className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={submit} className="space-y-4">
        <FormError>{error}</FormError>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          <Field label="Full name" required>
            {(id) => (
              <Input
                id={id}
                type="text"
                required
                maxLength={100}
                placeholder="e.g. Abebe Bikila"
                value={user.fullName}
                onChange={(e) => setUser({ ...user, fullName: e.target.value })}
              />
            )}
          </Field>
          <Field label="Username" required hint="3–50 characters: letters, digits, . _ -">
            {(id) => (
              <Input
                id={id}
                type="text"
                required
                placeholder="e.g. abebe"
                maxLength={50}
                autoComplete="off"
                value={user.username}
                onChange={(e) => setUser({ ...user, username: e.target.value })}
              />
            )}
          </Field>
          <Field label="Email address" required>
            {(id) => (
              <Input
                id={id}
                type="email"
                required
                maxLength={100}
                placeholder="e.g. abebe@nibbank.et"
                value={user.email}
                onChange={(e) => setUser({ ...user, email: e.target.value })}
              />
            )}
          </Field>
          <Field label="Department">
            {(id) => (
              <Input
                id={id}
                type="text"
                maxLength={100}
                placeholder="e.g. Core Banking Operations"
                value={user.department}
                onChange={(e) => setUser({ ...user, department: e.target.value })}
              />
            )}
          </Field>
        </div>

        <Field label="Temporary password" required>
          {(id) => (
            <>
              <Input
                id={id}
                type="password"
                required
                placeholder="Temporary password"
                autoComplete="new-password"
                maxLength={128}
                value={user.password}
                onChange={(e) => setUser({ ...user, password: e.target.value })}
                aria-describedby={passwordRulesId}
              />
              {user.password && <PasswordChecklist rules={passwordRules} id={passwordRulesId} />}
            </>
          )}
        </Field>

        <fieldset>
          <legend className="text-sm font-medium text-fg mb-2">Initial roles</legend>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
            {roles.map((r) => {
              const rName = r.name;
              return (
                <CheckCard
                  key={rName}
                  checked={user.roles.includes(rName)}
                  onChange={(checked) =>
                    setUser({
                      ...user,
                      roles: checked ? [...user.roles, rName] : user.roles.filter((item) => item !== rName),
                    })
                  }
                  title={rName}
                />
              );
            })}
          </div>
        </fieldset>

        <div className="flex flex-wrap justify-end gap-2 pt-4 border-t border-line">
          <Button variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" icon={UserPlus} loading={saving}>
            Create account
          </Button>
        </div>
      </form>
    </Modal>
  );
}
