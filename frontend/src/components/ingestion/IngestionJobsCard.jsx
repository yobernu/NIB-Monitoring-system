import React, { useCallback, useEffect, useRef, useState } from 'react';
import { FileStack, RefreshCw } from 'lucide-react';
import { Link } from 'react-router-dom';
import { ingestionApi, getErrorMessage } from '../../api/client';
import { useVisiblePolling } from '../../state/TelemetryProvider';
import { formatRelativeTime } from '../servers/NodeMetrics';
import { Badge, Card, CardHeader, EmptyState, IconButton, Skeleton, Table, TBody, TD, TH, THead, TR, ErrorState, StaleDataNotice } from '../ui';
import { JobProgressBar, JobStatusBadge } from './JobStatus';
import { JOB_SOURCE_LABELS, JOB_STATUS, formatBytes, formatCount, isActiveJob, jobPercent, reasonLabel } from './jobModel';

export const JOBS_LIMIT = 10;
/** Refresh cadence while at least one job is queued or running (no polling otherwise). */
export const JOBS_POLL_INTERVAL_MS = 2000;

/**
 * Latest ingestion jobs (uploads and directory-watcher files) with live progress. SERVERS_MANAGE only — the caller
 * decides whether to render it. Polls only while a job is active; bump `refreshKey` after queueing an upload.
 * `onJobFinished(job)` fires when a job this card saw as active completes (e.g. to refresh telemetry), and also
 * when `trackJobId` (the upload just queued) is first seen already completed.
 */
export default function IngestionJobsCard({ refreshKey = 0, trackJobId = null, onJobFinished, limit = JOBS_LIMIT }) {
  const [jobs, setJobs] = useState([]);
  const [loaded, setLoaded] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const seen = useRef(new Map()); // job id -> last status
  const requestSeq = useRef(0);
  const onJobFinishedRef = useRef(onJobFinished);
  onJobFinishedRef.current = onJobFinished;
  const trackJobIdRef = useRef(trackJobId);
  trackJobIdRef.current = trackJobId;

  const load = useCallback(
    async (silent = false) => {
      const seq = ++requestSeq.current;
      if (!silent) setLoading(true);
      try {
        const res = await ingestionApi.listJobs({ page: 0, size: limit });
        if (seq !== requestSeq.current) return;
        const next = Array.isArray(res?.data?.jobs) ? res.data.jobs : [];
        next.forEach((job) => {
          const before = seen.current.get(job.id);
          const status = String(job.status || '').toUpperCase();
          const wasActive = before === JOB_STATUS.QUEUED || before === JOB_STATUS.RUNNING;
          const isTracked = trackJobIdRef.current !== null && String(job.id) === String(trackJobIdRef.current);
          if (status === JOB_STATUS.COMPLETED && (wasActive || (isTracked && before !== JOB_STATUS.COMPLETED))) {
            onJobFinishedRef.current?.(job);
          }
          seen.current.set(job.id, status);
        });
        setJobs(next);
        setError(null);
      } catch (err) {
        if (seq !== requestSeq.current) return;
        setError(getErrorMessage(err, 'Ingestion jobs could not be loaded.'));
      } finally {
        if (seq === requestSeq.current) {
          setLoaded(true);
          if (!silent) setLoading(false);
        }
      }
    },
    [limit]
  );

  // Initial load and every explicit refresh request (e.g. right after an upload was queued)
  useEffect(() => {
    load(false);
  }, [load, refreshKey]);

  const hasActive = jobs.some(isActiveJob);
  useVisiblePolling(() => load(true), JOBS_POLL_INTERVAL_MS, hasActive);

  return (
    <Card padded={false} className="overflow-hidden">
      <div className="px-5 pt-5">
        <CardHeader
          title="Recent ingestion jobs"
          description={hasActive ? 'Uploads and watched files · updating live' : 'Uploads and watched files'}
          icon={FileStack}
          actions={
            <div className="flex items-center gap-2">
              <Link to="/ingestion" className="text-sm font-medium text-primary hover:underline">View all</Link>
              <IconButton icon={RefreshCw} label="Refresh ingestion jobs" variant="secondary" size="sm" onClick={() => load(false)} disabled={loading} />
            </div>
          }
        />
      </div>

      {/* screen readers hear when uploads start and finish without polling the table */}
      <p className="sr-only" aria-live="polite">
        {hasActive ? `${jobs.filter(isActiveJob).length} ingestion job(s) in progress` : jobs.length ? 'No ingestion jobs in progress' : ''}
      </p>

      {error && jobs.length > 0 && (
        <StaleDataNotice className="mx-5 mb-3" message={error} onRetry={() => load(false)} retrying={loading} />
      )}

      <Table caption="Recent ingestion jobs">
        <THead>
          <tr>
            <TH>File</TH>
            <TH>Node</TH>
            <TH>Status</TH>
            <TH align="right">Ingested / skipped</TH>
            <TH className="hidden lg:table-cell">Finished</TH>
          </tr>
        </THead>
        <TBody>
          {!loaded && loading &&
            [0, 1, 2].map((i) => (
              <tr key={`sk-${i}`} aria-hidden="true">
                <TD colSpan={5}><Skeleton className="h-6 w-full" /></TD>
              </tr>
            ))}

          {loaded && jobs.length === 0 && error && (
            <tr>
              <td colSpan={5}>
                <ErrorState title="Ingestion jobs could not be loaded" message={error} onRetry={() => load(false)} retrying={loading} />
              </td>
            </tr>
          )}

          {loaded && jobs.length === 0 && !error && (
            <tr>
              <td colSpan={5}>
                <EmptyState icon={FileStack} title="No ingestion jobs yet" description="Uploaded and watched log files appear here with their progress." />
              </td>
            </tr>
          )}

          {jobs.map((job) => {
            const status = String(job.status || '').toUpperCase();
            return (
              <TR key={job.id}>
                <TD>
                  <div className="min-w-[10rem] max-w-[18rem]">
                    <span className="block truncate font-medium text-fg" title={job.fileName}>{job.fileName || '—'}</span>
                    <span className="flex items-center gap-1.5 text-xs text-muted">
                      <Badge tone={job.source === 'WATCHER' ? 'accent' : 'neutral'}>{JOB_SOURCE_LABELS[job.source] || job.source || 'Upload'}</Badge>
                      {job.totalBytes ? formatBytes(job.totalBytes) : null}
                      {job.createdBy ? <span>· {job.createdBy}</span> : null}
                    </span>
                  </div>
                </TD>
                <TD className="font-mono text-xs whitespace-nowrap">{job.serverName || '—'}</TD>
                <TD>
                  <div className="flex min-w-[9rem] flex-col gap-1.5">
                    <div className="flex items-center gap-2">
                      <JobStatusBadge status={status} />
                      {isActiveJob(job) && <span className="text-xs tabular text-muted">{jobPercent(job)}%</span>}
                    </div>
                    {isActiveJob(job) && <JobProgressBar job={job} />}
                    {status === JOB_STATUS.FAILED && job.errorMessage && (
                      <span className="block max-w-[16rem] truncate text-xs text-danger" title={job.errorMessage}>{job.errorMessage}</span>
                    )}
                    {status === JOB_STATUS.REJECTED && (
                      <span className="block max-w-[16rem] truncate text-xs text-warning" title={job.errorMessage || ''}>{reasonLabel(job.reasonCode)}</span>
                    )}
                  </div>
                </TD>
                <TD
                  align="right"
                  className="tabular whitespace-nowrap"
                  title={`${formatCount(job.ingestedCount)} entries stored, ${formatCount(job.filteredCount)} filtered, ${formatCount(job.skippedCount)} unreadable`}
                >
                  {formatCount(job.ingestedCount)} <span className="text-muted">/ {formatCount(job.skippedCount)}</span>
                </TD>
                <TD className="hidden lg:table-cell text-xs text-muted whitespace-nowrap">
                  {job.finishedAt ? <time dateTime={job.finishedAt} title={String(job.finishedAt).replace('T', ' ')}>{formatRelativeTime(job.finishedAt)}</time> : '—'}
                </TD>
              </TR>
            );
          })}
        </TBody>
      </Table>
    </Card>
  );
}
