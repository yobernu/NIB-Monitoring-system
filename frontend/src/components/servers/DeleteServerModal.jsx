import React, { useState } from 'react';
import { Trash2 } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Input } from '../ui';
import { serversApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';

/**
 * Destructive removal of a monitored node (ROLE_ADMIN). The operator must type the exact node name.
 * The backend refuses (409) while stored logs still reference the node; that message is shown here.
 */
export default function DeleteServerModal({ server, onClose, onDeleted }) {
  const toast = useToast();
  const [confirmation, setConfirmation] = useState('');
  const [deleting, setDeleting] = useState(false);
  const [error, setError] = useState(null);
  const matches = confirmation.trim() === server.name;

  const submit = async (e) => {
    e.preventDefault();
    if (!matches || deleting) return;
    setDeleting(true);
    setError(null);
    try {
      await serversApi.deleteServer(server.name);
      toast.success(`Server ${server.name} removed.`);
      onDeleted?.(server.name);
      onClose?.();
    } catch (err) {
      setError(getErrorMessage(err));
    } finally {
      setDeleting(false);
    }
  };

  return (
    <Modal
      title={`Delete ${server.name}`}
      description="Removing a node stops its attribution in uploads and the watcher. Nodes that still have stored logs cannot be removed."
      onClose={deleting ? undefined : onClose}
      dismissible={!deleting}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-danger-soft text-danger">
          <Trash2 className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={submit} className="space-y-4">
        {error && (
          <p role="alert" className="rounded-xl border border-danger/25 bg-danger-soft px-3 py-2 text-sm text-danger">{error}</p>
        )}
        <Field label="Type the node name to confirm" hint={`Enter "${server.name}" exactly.`}>
          {(id) => (
            <Input
              id={id}
              value={confirmation}
              onChange={(e) => setConfirmation(e.target.value)}
              autoComplete="off"
              spellCheck={false}
              className="font-mono"
              placeholder={server.name}
            />
          )}
        </Field>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={deleting}>Cancel</Button>
          <Button type="submit" variant="danger" icon={Trash2} disabled={!matches} loading={deleting}>
            Delete server
          </Button>
        </div>
      </form>
    </Modal>
  );
}
