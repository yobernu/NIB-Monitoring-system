import React, { useState } from 'react';
import { UserCog } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Input } from '../ui';
import { usersApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import { FormError } from './CheckCard';

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** Edit a staff member's profile (full name, e-mail, department). Username, roles and status are edited elsewhere. */
export default function EditProfileModal({ user, onClose, onSaved }) {
  const toast = useToast();
  const [form, setForm] = useState({
    fullName: user.fullName || '',
    email: user.email || '',
    department: user.department || '',
  });
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(null);

  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value }));

  const submit = async (e) => {
    e.preventDefault();
    const fullName = form.fullName.trim();
    const email = form.email.trim();
    if (!fullName) {
      setError('Full name is required.');
      return;
    }
    if (!EMAIL.test(email)) {
      setError('Enter a valid e-mail address.');
      return;
    }
    setSaving(true);
    setError(null);
    try {
      await usersApi.updateUser(user.id, { fullName, email, department: form.department.trim() });
      toast.success(`Profile of @${user.username} updated.`);
      onSaved?.();
      onClose?.();
    } catch (err) {
      setError(getErrorMessage(err, 'Profile could not be updated.'));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title={`Edit profile · @${user.username}`}
      description="Update the staff member's name, e-mail and department. The username cannot be changed."
      onClose={saving ? undefined : onClose}
      dismissible={!saving}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
          <UserCog className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={submit} noValidate className="space-y-4">
        <FormError>{error}</FormError>
        <Field label="Full name" required>
          {(id) => <Input id={id} value={form.fullName} onChange={set('fullName')} maxLength={100} autoComplete="off" />}
        </Field>
        <Field label="E-mail" required>
          {(id) => <Input id={id} type="email" value={form.email} onChange={set('email')} maxLength={100} autoComplete="off" />}
        </Field>
        <Field label="Department">
          {(id) => <Input id={id} value={form.department} onChange={set('department')} maxLength={100} />}
        </Field>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={saving}>Cancel</Button>
          <Button type="submit" loading={saving}>Save profile</Button>
        </div>
      </form>
    </Modal>
  );
}
