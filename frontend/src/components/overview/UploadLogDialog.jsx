import React, { useId, useRef, useState } from 'react';
import { AlertTriangle, CheckCircle2, UploadCloud } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Select } from '../ui';
import { logsApi, getErrorMessage, getErrorCode } from '../../api/client';
import { useToast } from '../Toast';
import { useIngestionJob } from '../ingestion/useIngestionJob';
import { JobProgressBar, JobStatusBadge } from '../ingestion/JobStatus';
import { JOB_STATUS, formatCount, formatDuration, isActiveJob, jobPercent, reasonLabel } from '../ingestion/jobModel';

/** Node identifier as sent by GET /api/servers (`name`), with a legacy fallback. */
export const nodeName = (server) => server?.name || server?.serverName || null;

/** Maps the documented 409 / 503 upload rejections to an explanation shown inside the dialog. */
function describeRejection(err) {
  const code = getErrorCode(err);
  const status = err?.response?.status;
  const message = getErrorMessage(err, '');
  if (code === 'DUPLICATE_FILE' || (status === 409 && !code)) {
    return { title: 'This file was already ingested', message: message || 'The same file was already ingested or is being ingested for this node.' };
  }
  if (code === 'INGESTION_QUEUE_FULL' || status === 503) {
    return {
      title: 'The ingestion queue is full',
      message: message || 'The server is busy with other files. Try again in a few minutes.',
    };
  }
  return null;
}

const NOTICE_TONES = {
  danger: 'border-danger/25 bg-danger-soft text-danger',
  warning: 'border-warning/25 bg-warning-soft text-warning',
  success: 'border-success/25 bg-success-soft text-success',
};

function Notice({ tone, title, children }) {
  const problem = tone === 'danger' || tone === 'warning';
  const Icon = problem ? AlertTriangle : CheckCircle2;
  return (
    <div
      role={problem ? 'alert' : 'status'}
      className={`flex gap-2 rounded-xl border px-3.5 py-2.5 text-sm ${NOTICE_TONES[tone] || NOTICE_TONES.success}`}
    >
      <Icon className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
      <div className="min-w-0">
        <p className="font-medium">{title}</p>
        {children && <p className="mt-0.5 break-words">{children}</p>}
      </div>
    </div>
  );
}

/** Live progress of one queued upload. Polls the job until it completes or fails; stops when unmounted. */
function UploadJobProgress({ initialJob, onFinished }) {
  const startedAt = useRef(Date.now());
  const finishedAt = useRef(null);
  const { job: polled, error } = useIngestionJob(initialJob.id, {
    initialJob,
    onFinished: (job) => {
      finishedAt.current = Date.now();
      onFinished(job);
    },
  });
  const job = polled || initialJob;
  const status = String(job.status || '').toUpperCase();
  const active = isActiveJob(job);
  const elapsedMs =
    !active && job.durationMs !== null && job.durationMs !== undefined
      ? job.durationMs
      : (finishedAt.current || Date.now()) - startedAt.current;

  return (
    <div className="space-y-4" aria-live="polite">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <p className="font-medium text-fg break-all">{job.fileName || initialJob.fileName}</p>
          <p className="text-xs text-muted">
            to <span className="font-mono">{job.serverName || initialJob.serverName}</span> · job #{initialJob.id}
          </p>
        </div>
        <JobStatusBadge status={status} />
      </div>

      <div>
        <div className="flex items-center justify-between text-xs mb-1.5">
          <span className="text-muted">{active ? 'Ingesting…' : 'Finished'}</span>
          <span className="tabular font-medium text-fg">{jobPercent(job)}%</span>
        </div>
        <JobProgressBar job={job} label="Upload ingestion progress" />
      </div>

      <dl className="grid grid-cols-2 gap-3 text-sm sm:grid-cols-4">
        <div>
          <dt className="text-xs text-muted">Ingested</dt>
          <dd className="tabular font-medium text-fg">{formatCount(job.ingestedCount)}</dd>
        </div>
        <div>
          <dt className="text-xs text-muted" title="Framework chatter and entries below the node's minimum level, dropped on purpose">Filtered</dt>
          <dd className="tabular font-medium text-fg">{formatCount(job.filteredCount)}</dd>
        </div>
        <div>
          <dt className="text-xs text-muted" title="Entries that could not be parsed or stored">Skipped</dt>
          <dd className="tabular font-medium text-fg">{formatCount(job.skippedCount)}</dd>
        </div>
        <div>
          <dt className="text-xs text-muted">Elapsed</dt>
          <dd className="tabular font-medium text-fg">{formatDuration(elapsedMs) || '—'}</dd>
        </div>
      </dl>

      {status === JOB_STATUS.COMPLETED && (
        <Notice tone="success" title="Ingestion complete">
          {[
            `${formatCount(job.ingestedCount)} log entries saved`,
            Number(job.filteredCount) > 0 ? `${formatCount(job.filteredCount)} noise entries filtered` : null,
            Number(job.skippedCount) > 0 ? `${formatCount(job.skippedCount)} entries could not be parsed` : null,
            Number(job.redactedCount) > 0 ? `secrets removed from ${formatCount(job.redactedCount)} entries` : null,
            Number(job.historicalErrorCount) > 0 ? `${formatCount(job.historicalErrorCount)} older errors summarised in one alert` : null,
          ].filter(Boolean).join(', ') + '.'}
        </Notice>
      )}
      {status === JOB_STATUS.FAILED && (
        <Notice tone="danger" title="Ingestion failed">
          {job.errorMessage || 'The server could not ingest this file.'}
        </Notice>
      )}
      {status === JOB_STATUS.REJECTED && (
        <Notice tone="warning" title={`Not ingested: ${reasonLabel(job.reasonCode) || 'file refused'}`}>
          {job.errorMessage || 'The server refused this file; nothing was stored.'}
        </Notice>
      )}
      {active && error && <p className="text-xs text-danger">{error}</p>}
      {active && <p className="text-xs text-muted">You can close this window — ingestion continues on the server.</p>}
    </div>
  );
}

/**
 * Upload a .log/.txt file to an explicitly chosen server node (FR-1.2). The server queues the file and ingests it
 * asynchronously; the dialog then follows the job's progress.
 * The caller must only render this for users holding SERVERS_MANAGE.
 */
export default function UploadLogDialog({ servers = [], defaultNode = '', onClose, onUploaded, onQueued }) {
  const toast = useToast();
  const nodes = (Array.isArray(servers) ? servers : []).map(nodeName).filter(Boolean);
  const [node, setNode] = useState(nodes.includes(defaultNode) ? defaultNode : nodes[0] || '');
  const [file, setFile] = useState(null);
  const [uploading, setUploading] = useState(false);
  const [rejection, setRejection] = useState(null);
  const [queuedJob, setQueuedJob] = useState(null);
  const [finished, setFinished] = useState(false);
  const fileHintId = useId();

  const submit = async (e) => {
    e.preventDefault();
    if (!file || !node || uploading) return;
    setUploading(true);
    setRejection(null);
    try {
      const res = await logsApi.uploadLogFile(file, node);
      const data = res?.data || {};
      if (data.jobId === null || data.jobId === undefined) {
        // Defensive: a synchronous (legacy) response has nothing to follow
        toast.success(data.message || `Uploaded ${file.name} to ${node}`);
        onUploaded?.();
        onClose?.();
        return;
      }
      setFinished(false);
      setQueuedJob({
        id: data.jobId,
        status: data.status || JOB_STATUS.QUEUED,
        fileName: data.fileName || file.name,
        serverName: data.serverName || node,
        progressPercent: 0,
        ingestedCount: 0,
        filteredCount: 0,
        skippedCount: 0,
      });
      onQueued?.(data);
    } catch (err) {
      const reason = describeRejection(err);
      if (reason) setRejection(reason);
      else toast.error('Upload failed: ' + getErrorMessage(err));
    } finally {
      setUploading(false);
    }
  };

  const handleFinished = (job) => {
    setFinished(true);
    const name = job.fileName || queuedJob?.fileName;
    if (String(job.status).toUpperCase() === JOB_STATUS.COMPLETED) {
      toast.success(`${name}: ingested ${formatCount(job.ingestedCount)} log entries into ${job.serverName || node}.`);
      onUploaded?.(job);
    } else {
      toast.error(`Ingestion of ${name} failed.`);
    }
  };

  const close = () => {
    if (queuedJob && !finished) {
      toast.info(`${queuedJob.fileName} is still being ingested — follow it under Servers › Recent ingestion jobs.`);
    }
    onClose?.();
  };

  const uploadAnother = () => {
    setQueuedJob(null);
    setFinished(false);
    setFile(null);
    setRejection(null);
  };

  return (
    <Modal
      title="Upload log file"
      description={
        queuedJob
          ? 'The file was received and is being ingested in the background.'
          : 'Parse a .log or .txt file (max 50 MB) and attribute its entries to a server node.'
      }
      onClose={uploading ? undefined : close}
      dismissible={!uploading}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary">
          <UploadCloud className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      {queuedJob ? (
        <div className="space-y-4">
          <UploadJobProgress key={queuedJob.id} initialJob={queuedJob} onFinished={handleFinished} />
          <div className="flex justify-end gap-2 pt-2">
            {finished ? (
              <>
                <Button variant="secondary" onClick={uploadAnother}>Upload another</Button>
                <Button onClick={close}>Done</Button>
              </>
            ) : (
              <Button variant="secondary" onClick={close}>Close</Button>
            )}
          </div>
        </div>
      ) : (
        <form onSubmit={submit} className="space-y-4">
          {rejection && (
            <Notice tone="danger" title={rejection.title}>
              {rejection.message}
            </Notice>
          )}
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
                  onChange={(e) => {
                    setFile(e.target.files?.[0] || null);
                    setRejection(null);
                  }}
                  className="block w-full text-sm text-muted file:mr-3 file:rounded-lg file:border-0 file:bg-primary-soft file:px-3 file:py-2 file:text-sm file:font-medium file:text-primary hover:file:bg-primary-soft-strong file:cursor-pointer cursor-pointer"
                />
                <p id={fileHintId} className="text-xs text-muted">Accepted: .log, .txt · large files are ingested in the background</p>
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
      )}
    </Modal>
  );
}
