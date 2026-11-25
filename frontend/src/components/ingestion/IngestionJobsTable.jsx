import React, { useCallback, useEffect, useRef, useState } from 'react';
import { FileStack, RotateCcw } from 'lucide-react';
import { ingestionApi, getErrorMessage } from '../../api/client';
import { useVisiblePolling } from '../../state/TelemetryProvider';
import { useDebouncedValue } from '../../hooks/useDebouncedValue';
import { formatRelativeTime } from '../servers/NodeMetrics';
import { Badge, Button, Card, EmptyState, ErrorState, Field, Input, Pagination, SearchInput, Select, Skeleton, StaleDataNotice, Table, TBody, TD, TH, THead, TR } from '../ui';
import { JobProgressBar, JobStatusBadge } from './JobStatus';
import { JOB_SOURCE_LABELS, JOB_STATUS_FILTERS, formatBytes, formatCount, isActiveJob, jobPercent, reasonLabel } from './jobModel';
import JobDetailSheet from './JobDetailSheet';
import RetryJobDialog from './RetryJobDialog';

export const PAGE_SIZE = 20;
export const ACTIVE_POLL_INTERVAL_MS = 3000;
const UNROUTED = '_unrouted';

export const EMPTY_JOB_FILTERS = Object.freeze({ status: '', source: '', serverName: '', from: '', to: '', q: '' });

/** Full ingestion history with filters, paging, details and retry (SERVERS_MANAGE). */
export default function IngestionJobsTable({ filters, onFiltersChange, nodes = [], onChanged }) {
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ jobs: [], totalItems: 0, totalPages: 0 });
  const [loaded, setLoaded] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const [detail, setDetail] = useState(null);
  const [retrying, setRetrying] = useState(null);
  const [nameInput, setNameInput] = useState(filters.q || '');
  const q = useDebouncedValue(nameInput.trim(), 350, (v) => v === '');
  const seq = useRef(0);

  useEffect(() => {
    if (q !== (filters.q || '')) onFiltersChange({ ...filters, q });
  }, [q]); // eslint-disable-line react-hooks/exhaustive-deps -- only the debounced box drives this

  const load = useCallback(
    async (silent = false) => {
      const mine = ++seq.current;
      if (!silent) setLoading(true);
      try {
        const params = { page, size: PAGE_SIZE };
        Object.entries(filters).forEach(([k, v]) => {
          if (v) params[k] = v;
        });
        const res = await ingestionApi.listJobs(params);
        if (mine !== seq.current) return;
        setData({
          jobs: Array.isArray(res?.data?.jobs) ? res.data.jobs : [],
          totalItems: Number(res?.data?.totalItems) || 0,
          totalPages: Number(res?.data?.totalPages) || 0,
        });
        setError(null);
      } catch (err) {
        if (mine !== seq.current) return;
        setError(getErrorMessage(err, 'Ingestion jobs could not be loaded.'));
      } finally {
        if (mine === seq.current) {
          setLoaded(true);
          if (!silent) setLoading(false);
        }
      }
    },
    [filters, page]
  );

  useEffect(() => {
    load(false);
  }, [load]);
  const hasActive = data.jobs.some(isActiveJob);
  useVisiblePolling(() => load(true), ACTIVE_POLL_INTERVAL_MS, hasActive);

  const setFilter = (key, value) => {
    setPage(0);
    onFiltersChange({ ...filters, [key]: value });
  };

  const openJob = async (id) => {
    try {
      const res = await ingestionApi.getJob(id);
      setDetail(res?.data || null);
    } catch (err) {
      setError(getErrorMessage(err, `Job #${id} could not be loaded.`));
    }
  };

  const afterRetry = (next) => {
    setDetail(null);
    load(false);
    onChanged?.(next);
  };

  return (
    <Card padded={false} className="overflow-hidden">
      <div className="grid gap-3 p-5 sm:grid-cols-2 lg:grid-cols-6 border-b border-line">
        <Field label="Status" className="lg:col-span-1">
          {(id) => (
            <Select id={id} size="sm" value={filters.status} onChange={(e) => setFilter('status', e.target.value)}>
              {JOB_STATUS_FILTERS.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
            </Select>
          )}
        </Field>
        <Field label="Node">
          {(id) => (
            <Select id={id} size="sm" value={filters.serverName} onChange={(e) => setFilter('serverName', e.target.value)}>
              <option value="">All nodes</option>
              {nodes.map((n) => <option key={n} value={n}>{n}</option>)}
              <option value={UNROUTED}>No node (unattributed)</option>
            </Select>
          )}
        </Field>
        <Field label="Source">
          {(id) => (
            <Select id={id} size="sm" value={filters.source} onChange={(e) => setFilter('source', e.target.value)}>
              <option value="">Uploads and folders</option>
              <option value="WATCHER">Folder deliveries</option>
              <option value="UPLOAD">Uploads</option>
            </Select>
          )}
        </Field>
        <Field label="From">
          {(id) => <Input id={id} size="sm" type="date" value={filters.from} max={filters.to || undefined} onChange={(e) => setFilter('from', e.target.value)} />}
        </Field>
        <Field label="To">
          {(id) => <Input id={id} size="sm" type="date" value={filters.to} min={filters.from || undefined} onChange={(e) => setFilter('to', e.target.value)} />}
        </Field>
        <Field label="File name">
          {(id) => <SearchInput id={id} size="sm" value={nameInput} maxLength={100} placeholder="part of the name" onChange={(e) => setNameInput(e.target.value)} />}
        </Field>
      </div>

      {error && loaded && data.jobs.length > 0 && <StaleDataNotice className="mx-5 mt-3" message={error} onRetry={() => load(false)} retrying={loading} />}

      <Table caption="Ingestion jobs">
        <THead>
          <tr>
            <TH>Job</TH>
            <TH>Node</TH>
            <TH>Status</TH>
            <TH align="right">Stored / skipped</TH>
            <TH className="hidden lg:table-cell">Created</TH>
            <TH><span className="sr-only">Actions</span></TH>
          </tr>
        </THead>
        <TBody>
          {!loaded && loading && [0, 1, 2].map((i) => (
            <tr key={`sk-${i}`} aria-hidden="true"><TD colSpan={6}><Skeleton className="h-6 w-full" /></TD></tr>
          ))}
          {loaded && data.jobs.length === 0 && error && (
            <tr><td colSpan={6}><ErrorState title="Ingestion jobs could not be loaded" message={error} onRetry={() => load(false)} retrying={loading} /></td></tr>
          )}
          {loaded && data.jobs.length === 0 && !error && (
            <tr><td colSpan={6}><EmptyState icon={FileStack} title="No ingestion jobs match" description="Uploads and files delivered to the watch folders appear here." /></td></tr>
          )}
          {data.jobs.map((job) => (
            <TR key={job.id} onClick={() => setDetail(job)} label={`Details of job ${job.id}, ${job.fileName}`}>
              <TD>
                <div className="min-w-[10rem] max-w-[20rem]">
                  <span className="block truncate font-medium text-fg" title={job.fileName}>{job.fileName || '—'}</span>
                  <span className="flex flex-wrap items-center gap-1.5 text-xs text-muted">
                    #{job.id}
                    <Badge tone={job.source === 'WATCHER' ? 'accent' : 'neutral'}>{JOB_SOURCE_LABELS[job.source] || job.source}</Badge>
                    {job.totalBytes ? formatBytes(job.totalBytes) : null}
                  </span>
                </div>
              </TD>
              <TD className="font-mono text-xs whitespace-nowrap">{job.serverName || <span className="text-muted">no node</span>}</TD>
              <TD>
                <div className="flex min-w-[10rem] flex-col gap-1.5">
                  <div className="flex items-center gap-2">
                    <JobStatusBadge status={job.status} />
                    {isActiveJob(job) && <span className="text-xs tabular text-muted">{jobPercent(job)}%</span>}
                  </div>
                  {isActiveJob(job) && <JobProgressBar job={job} />}
                  {job.reasonCode && (
                    <span className="block max-w-[18rem] truncate text-xs text-muted" title={job.errorMessage || ''}>{reasonLabel(job.reasonCode)}</span>
                  )}
                </div>
              </TD>
              <TD align="right" className="tabular whitespace-nowrap">
                {formatCount(job.ingestedCount)} <span className="text-muted">/ {formatCount(job.skippedCount)}</span>
              </TD>
              <TD className="hidden lg:table-cell text-xs text-muted whitespace-nowrap">
                {job.createdAt ? <time dateTime={job.createdAt}>{formatRelativeTime(job.createdAt)}</time> : '—'}
              </TD>
              <TD align="right">
                {job.retryable && (
                  <Button size="sm" variant="secondary" icon={RotateCcw} onClick={(e) => { e.stopPropagation(); setRetrying(job); }}>
                    Retry
                  </Button>
                )}
              </TD>
            </TR>
          ))}
        </TBody>
      </Table>
      <Pagination page={page} totalPages={data.totalPages} totalItems={data.totalItems} pageSize={PAGE_SIZE} onPageChange={setPage} itemLabel="jobs" disabled={loading} />

      {detail && (
        <JobDetailSheet job={detail} onClose={() => setDetail(null)} onRetry={(j) => { setDetail(null); setRetrying(j); }} onOpenJob={openJob} />
      )}
      {retrying && (
        <RetryJobDialog job={retrying} nodes={nodes} onClose={() => setRetrying(null)} onRetried={afterRetry} />
      )}
    </Card>
  );
}
