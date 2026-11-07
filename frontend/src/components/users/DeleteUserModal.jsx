import React, { useState } from 'react';
import { UserX } from 'lucide-react';
import Modal from '../Modal';
import { Button } from '../ui';
import { usersApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import { FormError } from './CheckCard';

/**
 * Soft delete of a staff account: the backend deactivates and hides it; the username is never reused and
 * every audit record keeps its attribution. Self-delete and removing the last administrator are refused (400).
 */
export default function DeleteUserModal({ user, onClose, onDeleted }) {
  const toast = useToast();
  const [deleting, setDeleting] = useState(false);
  const [error, setError] = useState(null);

  const confirm = async () => {
    setDeleting(true);
    setError(null);
    try {
      await usersApi.deleteUser(user.id);
      toast.success(`@${user.username} deleted.`);
      onDeleted?.();
      onClose?.();
    } catch (err) {
      setError(getErrorMessage(err, 'The account could not be deleted.'));
    } finally {
      setDeleting(false);
    }
  };

  return (
    <Modal
      title={`Delete @${user.username}`}
      onClose={deleting ? undefined : onClose}
      dismissible={!deleting}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-danger-soft text-danger shrink-0">
          <UserX className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <div className="space-y-4">
        <FormError>{error}</FormError>
        <p className="text-sm text-fg">
          Delete the account of <span className="font-semibold">{user.fullName || user.username}</span>?
        </p>
        <ul className="list-disc pl-5 space-y-1 text-sm text-muted">
          <li>The account is deactivated and hidden from the staff directory; active sessions end immediately.</li>
          <li>Its username can never be reused.</li>
          <li>Audit history (PII access, incidents, alerts) is kept and stays attributed to this user.</li>
        </ul>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={deleting}>Cancel</Button>
          <Button variant="danger" icon={UserX} onClick={confirm} loading={deleting}>Delete account</Button>
        </div>
      </div>
    </Modal>
  );
}
