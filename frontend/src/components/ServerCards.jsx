import React, { useRef, useState } from 'react';
import { Server, UploadCloud, Check, MoreVertical, Pencil, Trash2 } from 'lucide-react';
import { logsApi, getErrorMessage, getErrorCode } from '../api/client';
import { useToast } from './Toast';
import { useAuth } from '../auth/AuthContext';
import { PERMISSIONS } from '../auth/permissions';
import { Badge, Button, DropdownMenu, EmptyState, IconButton, Select, StatusBadge, cx } from './ui';
import NodeMetrics from './servers/NodeMetrics';
import { errorRate, errorTone } from './overview/InfrastructureHealth';

const num = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
};

/**
 * Grid of monitored banking nodes (FR-7.1): status, address, format, volume and error rate.
 * Selecting a card (aria-pressed) lets the page filter its log table to that node.
 * Upload (FR-1.2) and status override require SERVERS_MANAGE; edit / delete of the node itself is ROLE_ADMIN.
 */
export default function ServerCards({ servers = [], selectedServer = null, onSelectServer, onUpdateStatus, onLogUploaded, onEdit, onDelete }) {
  const [uploadingServer, setUploadingServer] = useState(null);
  const fileInputRef = useRef(null);
  const toast = useToast();
  const { can, isAdmin } = useAuth();
  const canManage = can(PERMISSIONS.SERVERS_MANAGE);
  const canAdminister = isAdmin && (typeof onEdit === 'function' || typeof onDelete === 'function');

  const safeServers = Array.isArray(servers) ? servers.filter(Boolean) : [];

  const handleUploadClick = (serverName) => {
    if (!canManage) return;
    setUploadingServer(serverName);
    if (fileInputRef.current) {
      fileInputRef.current.value = '';
      fileInputRef.current.click();
    }
  };

  const handleFileChange = async (e) => {
    const file = e.target.files?.[0];
    if (!file || !uploadingServer || !canManage) return;
    try {
      const res = await logsApi.uploadLogFile(file, uploadingServer);
      const data = res?.data || {};
      if (data.jobId !== null && data.jobId !== undefined) {
        // 202: the file is queued; its progress is shown under "Recent ingestion jobs"
        toast.info(`${uploadingServer}: ${file.name} queued for ingestion (job #${data.jobId}).`);
      } else {
        const count = num(data.logCount);
        toast.success(`${uploadingServer}: ${data.message || `Uploaded ${file.name}`} (${count.toLocaleString()} entries saved)`);
      }
      onLogUploaded?.(data);
    } catch (err) {
      const code = getErrorCode(err);
      if (code === 'DUPLICATE_FILE') {
        toast.error(`${file.name} was already ingested: ${getErrorMessage(err)}`);
      } else if (code === 'INGESTION_QUEUE_FULL' || err?.response?.status === 503) {
        toast.error('The ingestion queue is full — try again in a few minutes.');
      } else {
        toast.error('Upload failed: ' + getErrorMessage(err));
      }
    } finally {
      setUploadingServer(null);
    }
  };

  if (safeServers.length === 0) {
    return <EmptyState icon={Server} title="No server nodes" description="Registered banking nodes will appear here." />;
  }

  return (
    <div>
      {/* Hidden file input shared by every card's upload button */}
      <input type="file" ref={fileInputRef} onChange={handleFileChange} accept=".log,.txt" className="hidden" tabIndex={-1} aria-hidden="true" />

      <div className="grid grid-cols-1 sm:grid-cols-2 2xl:grid-cols-4 gap-4">
        {safeServers.map((server, idx) => {
          const sName = server.name || server.serverName || `server-${idx + 1}`;
          const total = num(server.totalLogCount);
          const errors = num(server.errorLogCount);
          const rate = errorRate(server);
          const selected = selectedServer === sName;

          return (
            <article
              key={sName}
              data-testid="server-card"
              aria-label={sName}
              className={cx(
                'bg-surface border rounded-2xl shadow-card flex flex-col transition-colors',
                selected ? 'border-primary ring-2 ring-primary/15' : 'border-line hover:border-line-strong'
              )}
            >
              <button
                type="button"
                aria-pressed={selected}
                onClick={() => onSelectServer?.(selected ? null : sName)}
                className="text-left p-5 pb-4 rounded-t-2xl cursor-pointer focus-visible:outline-offset-[-2px]"
                title={selected ? `Show logs from all servers` : `Show logs from ${sName}`}
              >
                <div className="flex items-start justify-between gap-3">
                  <div className="flex items-center gap-3 min-w-0">
                    <span className={cx('inline-flex h-10 w-10 items-center justify-center rounded-xl shrink-0', selected ? 'bg-primary text-primary-fg' : 'bg-primary-soft text-primary')}>
                      {selected ? <Check className="w-5 h-5" aria-hidden="true" /> : <Server className="w-5 h-5" aria-hidden="true" />}
                    </span>
                    <div className="min-w-0">
                      <h3 className="text-sm font-semibold text-fg font-mono truncate">{sName}</h3>
                      <p className="text-xs text-muted truncate">{server.displayName || 'Banking node'}</p>
                    </div>
                  </div>
                  <StatusBadge status={server.status} />
                </div>

                <dl className="mt-4 grid grid-cols-2 gap-x-4 gap-y-3 text-sm">
                  <div className="min-w-0">
                    <dt className="text-xs text-muted">IP address</dt>
                    <dd className="font-mono text-fg truncate">{server.ipAddress || '—'}</dd>
                  </div>
                  <div className="min-w-0">
                    <dt className="text-xs text-muted">Log format</dt>
                    <dd className="truncate"><Badge tone="neutral" className="font-mono">{server.logFormat || 'UNKNOWN'}</Badge></dd>
                  </div>
                  <div>
                    <dt className="text-xs text-muted">Total logs</dt>
                    <dd className="font-semibold text-fg tabular">{total.toLocaleString()}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-muted">Errors</dt>
                    <dd className={cx('font-semibold tabular', errors > 0 ? 'text-danger' : 'text-fg')}>{errors.toLocaleString()}</dd>
                  </div>
                </dl>

                <div className="mt-4">
                  <div className="flex items-center justify-between text-xs text-muted mb-1.5">
                    <span>Error rate</span>
                    <span className="tabular font-medium text-fg">{rate.toFixed(1)}%</span>
                  </div>
                  <div
                    className="h-1.5 rounded-full bg-surface-2 overflow-hidden"
                    role="meter"
                    aria-label={`${sName} error rate`}
                    aria-valuemin={0}
                    aria-valuemax={100}
                    aria-valuenow={Number(rate.toFixed(1))}
                  >
                    <div className={cx('h-full rounded-full', errorTone(rate))} style={{ width: `${Math.min(100, Math.max(rate, rate > 0 ? 2 : 0))}%` }} />
                  </div>
                </div>
              </button>

              <div className="px-5 pb-4" aria-label={`${sName} resource utilisation`} role="group">
                <NodeMetrics server={server} nodeName={sName} compact />
              </div>

              {(canManage || canAdminister) && (
                <div className="mt-auto flex items-center gap-2 border-t border-line px-5 py-3">
                  {canManage && (
                    <>
                      <Select
                        size="sm"
                        aria-label={`Set status of ${sName}`}
                        value={(server.status || 'ONLINE').toUpperCase()}
                        onChange={(e) => onUpdateStatus?.(sName, e.target.value)}
                        className="flex-1 min-w-0"
                      >
                        <option value="ONLINE">Online</option>
                        <option value="DEGRADED">Degraded</option>
                        <option value="OFFLINE">Offline</option>
                      </Select>
                      <Button
                        size="sm"
                        variant="soft"
                        icon={UploadCloud}
                        onClick={() => handleUploadClick(sName)}
                        title={`Upload log file directly to ${sName}`}
                        aria-label={`Upload log file directly to ${sName}`}
                        className="h-9"
                      >
                        Upload
                      </Button>
                    </>
                  )}
                  {canAdminister && (
                    <div className={cx(!canManage && 'ml-auto')}>
                      <DropdownMenu
                        label={`Manage ${sName}`}
                        items={[
                          ...(onEdit ? [{ id: 'edit', label: 'Edit server', icon: Pencil, onSelect: () => onEdit(server) }] : []),
                          ...(onDelete ? [{ id: 'delete', label: 'Delete server', icon: Trash2, tone: 'danger', onSelect: () => onDelete(server) }] : []),
                        ]}
                        trigger={(props) => (
                          <IconButton {...props} icon={MoreVertical} label={`Manage ${sName}`} size="sm" variant="secondary" className="h-9 w-9" />
                        )}
                      />
                    </div>
                  )}
                </div>
              )}
            </article>
          );
        })}
      </div>
    </div>
  );
}
