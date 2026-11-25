import React, { useState } from 'react';
import { RotateCcw } from 'lucide-react';
import Modal from '../Modal';
import { ingestionApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import { Button, Field, Select } from '../ui';
import { reasonLabel } from './jobModel';

/**
 * Retries a failed or fixable rejected folder delivery as a new job. Files that could not be attributed to a node
 * need the operator to choose the node (job.nodeChoiceRequired).
 */
export default function RetryJobDialog({ job, nodes = [], onClose, onRetried }) {
  const toast = useToast();
  const needsNode = job.nodeChoiceRequired === true;
  const [node, setNode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  const submit = async (e) => {
    e.preventDefault();
    if (needsNode && !node) {
      setError('Choose the node this file comes from.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const res = await ingestionApi.retryJob(job.id, needsNode ? node : undefined);
      toast.success(`Job #${job.id} retried as job #${res?.data?.id}.`);
      onRetried?.(res?.data);
      onClose();
    } catch (err) {
      setError(getErrorMessage(err, 'The job could not be retried.'));
      setBusy(false);
    }
  };

  return (
    <Modal
      title={`Retry job #${job.id}`}
      description={job.fileName}
      icon={<span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary"><RotateCcw className="w-4 h-4" aria-hidden="true" /></span>}
      onClose={busy ? undefined : onClose}
      dismissible={!busy}
      footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={busy}>Cancel</Button>
          <Button type="submit" form={`retry-${job.id}`} icon={RotateCcw} loading={busy}>Retry</Button>
        </div>
      }
    >
      <form id={`retry-${job.id}`} onSubmit={submit} className="space-y-4">
        <p className="text-sm text-muted">
          {job.status === 'FAILED'
            ? 'The file is taken again from failed/ and continues after the entries already stored — nothing is stored twice.'
            : `The file was not ingested (${reasonLabel(job.reasonCode) || job.reasonCode}). It is taken again from rejected/ as a new job.`}
        </p>
        {needsNode && (
          <Field label="Node" required hint="The node the file comes from. Its log format is used to read the file.">
            {(id) => (
              <Select id={id} value={node} onChange={(e) => setNode(e.target.value)} aria-required="true">
                <option value="">Choose a node…</option>
                {nodes.map((n) => <option key={n} value={n}>{n}</option>)}
              </Select>
            )}
          </Field>
        )}
        {error && <p role="alert" className="text-sm text-danger">{error}</p>}
      </form>
    </Modal>
  );
}
