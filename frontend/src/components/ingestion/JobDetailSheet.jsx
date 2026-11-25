import React from 'react';
import { FileText, RotateCcw } from 'lucide-react';
import Modal from '../Modal';
import { Badge, Button } from '../ui';
import { JobProgressBar, JobStatusBadge } from './JobStatus';
import { JOB_SOURCE_LABELS, formatBytes, formatCount, formatDuration, isActiveJob, jobPercent, reasonLabel } from './jobModel';

const when = (v) => (v ? String(v).replace('T', ' ').slice(0, 19) : '—');

function Row({ label, children }) {
  return (
    <div className="flex justify-between gap-4 py-1.5 border-b border-line last:border-0">
      <dt className="text-muted">{label}</dt>
      <dd className="text-right text-fg tabular break-all">{children}</dd>
    </div>
  );
}

function JobLink({ id, onOpenJob }) {
  if (!id) return '—';
  return onOpenJob ? (
    <button type="button" className="text-primary hover:underline cursor-pointer" onClick={() => onOpenJob(id)}>#{id}</button>
  ) : `#${id}`;
}

/** Everything about one ingestion job: outcome and reason, counters, positions, related jobs. */
export default function JobDetailSheet({ job, onClose, onRetry, onOpenJob }) {
  const reason = reasonLabel(job.reasonCode);
  return (
    <Modal title={`Ingestion job #${job.id}`} description={job.fileName} icon={<span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary"><FileText className="w-4 h-4" aria-hidden="true" /></span>} onClose={onClose} variant="sheet" maxWidth="max-w-lg">
      <div className="space-y-5 overflow-y-auto p-5">
        <div className="flex flex-wrap items-center gap-2">
          <JobStatusBadge status={job.status} />
          <Badge tone={job.source === 'WATCHER' ? 'accent' : 'neutral'}>{JOB_SOURCE_LABELS[job.source] || job.source}</Badge>
          <span className="font-mono text-xs text-muted">{job.serverName || 'no node'}</span>
        </div>

        {(reason || job.errorMessage) && (
          <div role="status" className="rounded-xl border border-line bg-surface-2 px-3.5 py-2.5 text-sm">
            {reason && <p className="font-medium text-fg">{reason}</p>}
            {job.errorMessage && <p className="text-muted mt-0.5">{job.errorMessage}</p>}
          </div>
        )}

        {isActiveJob(job) && (
          <div>
            <div className="flex justify-between text-xs mb-1.5"><span className="text-muted">Progress</span><span className="tabular">{jobPercent(job)}%</span></div>
            <JobProgressBar job={job} />
          </div>
        )}

        <section aria-label="Entries">
          <h3 className="text-sm font-semibold text-fg mb-1">Entries</h3>
          <dl className="text-sm">
            <Row label="Stored">{formatCount(job.ingestedCount)}</Row>
            <Row label="Filtered (framework chatter, below minimum level)">{formatCount(job.filteredCount)}</Row>
            <Row label="Skipped (unreadable)">{formatCount(job.skippedCount)}</Row>
            <Row label="Secrets removed from">{formatCount(job.redactedCount)}</Row>
            <Row label="Dated in the future (check the node time zone)">{formatCount(job.futureDatedCount)}</Row>
            <Row label="Older errors (summarised in one alert)">{formatCount(job.historicalErrorCount)}</Row>
          </dl>
        </section>

        <section aria-label="File">
          <h3 className="text-sm font-semibold text-fg mb-1">File</h3>
          <dl className="text-sm">
            {job.sourcePath && <Row label="Delivered as">{job.sourcePath}</Row>}
            <Row label="Size">{formatBytes(job.totalBytes)}</Row>
            <Row label="Read">{formatBytes(job.processedBytes)} · {formatCount(job.linesRead)} lines</Row>
            {job.startOffset > 0 && <Row label="Started after">{formatBytes(job.startOffset)} already stored</Row>}
            <Row label="Created">{when(job.createdAt)}{job.createdBy ? ` · ${job.createdBy}` : ''}</Row>
            <Row label="Finished">{when(job.finishedAt)}</Row>
            <Row label="Duration">{formatDuration(job.durationMs) || '—'}</Row>
            {job.attempts > 0 && <Row label="Attempts">{job.attempts}{job.nextRetryAt ? ` · next ${when(job.nextRetryAt)}` : ''}</Row>}
          </dl>
        </section>

        {(job.duplicateOfJobId || job.extendsJobId || job.retryOfJobId) && (
          <section aria-label="Related jobs">
            <h3 className="text-sm font-semibold text-fg mb-1">Related jobs</h3>
            <dl className="text-sm">
              {job.duplicateOfJobId && <Row label="Same content as"><JobLink id={job.duplicateOfJobId} onOpenJob={onOpenJob} /></Row>}
              {job.extendsJobId && <Row label="Continues"><JobLink id={job.extendsJobId} onOpenJob={onOpenJob} /></Row>}
              {job.retryOfJobId && <Row label="Retry of"><JobLink id={job.retryOfJobId} onOpenJob={onOpenJob} /></Row>}
            </dl>
          </section>
        )}

        {job.retryable && onRetry && (
          <Button icon={RotateCcw} onClick={() => onRetry(job)}>Retry this file</Button>
        )}
      </div>
    </Modal>
  );
}
