import React, { useId, useState } from 'react';
import { UploadCloud } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Select } from '../ui';
import { logsApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';

/** Node identifier as sent by GET /api/servers (`name`), with a legacy fallback. */
export const nodeName = (server) => server?.name || server?.serverName || null;

/**
 * Upload a .log/.txt file to an explicitly chosen server node (FR-1.2).
 * The caller must only render this for users holding SERVERS_MANAGE.
 */
export default function UploadLogDialog({ servers = [], defaultNode = '', onClose, onUploaded }) {
  const toast = useToast();
  const nodes = (Array.isArray(servers) ? servers : []).map(nodeName).filter(Boolean);
  const [node, setNode] = useState(nodes.includes(defaultNode) ? defaultNode : nodes[0] || '');
  const [file, setFile] = useState(null);
  const [uploading, setUploading] = useState(false);
  const fileHintId = useId();

  const submit = async (e) => {
    e.preventDefault();
    if (!file || !node || uploading) return;
    setUploading(true);
    try {
      const res = await logsApi.uploadLogFile(file, node);
      toast.success(res?.data?.message || `Uploaded ${file.name} to ${node}`);
      onUploaded?.();
      onClose?.();
    } catch (err) {
      toast.error('Upload failed: ' + getErrorMessage(err));
    } finally {
      setUploading(false);
    }
  };

  return (
    <Modal
      title="Upload log file"
      description="Parse a .log or .txt file (max 50 MB) and attribute its entries to a server node."
      onClose={uploading ? undefined : onClose}
      dismissible={!uploading}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary">
          <UploadCloud className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={submit} className="space-y-4">
        <Field label="Target node for log upload" required>
          {(id) => (
            <Select id={id} value={node} onChange={(e) => setNode(e.target.value)} required>
              {nodes.map((n) => (
                <option key={n} value={n}>{n}</option>
              ))}
            </Select>
          )}
        </Field>
        <Field label="Log file" required>
          {(id) => (
            <>
              <input
                id={id}
                type="file"
                accept=".log,.txt"
                aria-required="true"
                aria-describedby={fileHintId}
                onChange={(e) => setFile(e.target.files?.[0] || null)}
                className="block w-full text-sm text-muted file:mr-3 file:rounded-lg file:border-0 file:bg-primary-soft file:px-3 file:py-2 file:text-sm file:font-medium file:text-primary hover:file:bg-primary-soft-strong file:cursor-pointer cursor-pointer"
              />
              <p id={fileHintId} className="text-xs text-muted">Accepted: .log, .txt</p>
            </>
          )}
        </Field>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={uploading}>Cancel</Button>
          <Button type="submit" icon={UploadCloud} loading={uploading} disabled={!file || !node}>
            Upload
          </Button>
        </div>
      </form>
    </Modal>
  );
}
