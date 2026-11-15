import React, { useCallback, useEffect, useRef, useState } from 'react';
import { FileLock2, Filter, RotateCcw } from 'lucide-react';
import {
  Badge, Button, Card, EmptyState, ErrorState, Field, Input, PageHeader, Pagination, Skeleton, StaleDataNotice, Table, TBody,
  TD, TH, THead, TR,
} from '../components/ui';
import { auditApi, getErrorMessage } from '../api/client';
import { useTelemetry } from '../state/TelemetryProvider';

export const AUDIT_PAGE_SIZE = 20;
const EMPTY_FILTERS = Object.freeze({ operator: '', recordId: '', from: '', to: '' });

/** Applied filters -> GET /api/audit/pii query params (blank values are never sent). */
export function toAuditParams(filters, page) {
  const params = { page, size: AUDIT_PAGE_SIZE };
  if (filters.operator.trim()) params.operator = filters.operator.trim();
  if (filters.recordId.trim()) params.recordId = filters.recordId.trim();
  if (filters.from) params.from = filters.from;
  if (filters.to) params.to = filters.to;
  return params;
}

const ACTION_LABELS = { UNMASK_CUSTOMER_PII: 'Unmask customer PII' };
const actionLabel = (action) =>
  ACTION_LABELS[action] || String(action || 'ACCESS').toLowerCase().replace(/_/g, ' ').replace(/^\w/, (c) => c.toUpperCase());

const formatTime = (value) => (value ? String(value).replace('T', ' ').substring(0, 19) : '—');

/**
 * /audit — read-only view of the append-only PII access ledger (PII_DECRYPT).
 * Every unmask writes a row server-side; this page can only filter and read them.
 */
export default function AuditPage() {
  const { version } = useTelemetry();
  const [draft, setDraft] = useState({ ...EMPTY_FILTERS });
  const [applied, setApplied] = useState({ ...EMPTY_FILTERS });
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ auditLogs: [], totalItems: 0, totalPages: 1 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const requestSeq = useRef(0);

  const load = useCallback(
    async (targetPage, filters) => {
      const seq = ++requestSeq.current;
      setLoading(true);
      try {
        const res = await auditApi.getPiiAudit(toAuditParams(filters, targetPage));
        if (seq !== requestSeq.current) return;
        const body = res?.data || {};
        setData({
          auditLogs: Array.isArray(body.auditLogs) ? body.auditLogs : [],
          totalItems: Number(body.totalItems) || 0,
          totalPages: Number(body.totalPages) || 1,
        });
        setError(null);
      } catch (err) {
        if (seq === requestSeq.current) setError(getErrorMessage(err, 'The PII audit log could not be loaded.'));
      } finally {
        if (seq === requestSeq.current) setLoading(false);
      }
    },
    []
  );

  useEffect(() => {
    load(page, applied);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [page, applied, version]);

  const dateRangeInvalid = Boolean(draft.from && draft.to && draft.from > draft.to);

  const apply = (e) => {
    e.preventDefault();
    if (dateRangeInvalid) return;
    setApplied({ ...draft });
    setPage(0);
  };

  const reset = () => {
    setDraft({ ...EMPTY_FILTERS });
    setApplied({ ...EMPTY_FILTERS });
    setPage(0);
  };

  const rows = data.auditLogs;
  const showSkeleton = loading && rows.length === 0;
  const hasFilters = Object.values(applied).some(Boolean);

  return (
    <div className="space-y-6">
      <PageHeader description="Every customer-data unmask is recorded here and cannot be changed or deleted." />

      <Card>
        <form onSubmit={apply} aria-label="Filter the PII audit log" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-[1fr_1fr_1fr_1fr_auto] xl:items-end">
          <Field label="Operator">
            {(id) => (
              <Input
                id={id}
                size="sm"
                value={draft.operator}
                maxLength={50}
                placeholder="Username"
                onChange={(e) => setDraft((d) => ({ ...d, operator: e.target.value }))}
              />
            )}
          </Field>
          <Field label="Record ID">
            {(id) => (
              <Input
                id={id}
                size="sm"
                inputMode="numeric"
                value={draft.recordId}
                maxLength={19}
                placeholder="Log entry #"
                onChange={(e) => setDraft((d) => ({ ...d, recordId: e.target.value.replace(/\D/g, '') }))}
              />
            )}
          </Field>
          <Field label="From">
            {(id) => (
              <Input id={id} size="sm" type="date" value={draft.from} max={draft.to || undefined} onChange={(e) => setDraft((d) => ({ ...d, from: e.target.value }))} />
            )}
          </Field>
          <Field label="To" error={dateRangeInvalid ? 'End date must be on or after the start date.' : null}>
            {(id) => (
              <Input id={id} size="sm" type="date" value={draft.to} min={draft.from || undefined} onChange={(e) => setDraft((d) => ({ ...d, to: e.target.value }))} />
            )}
          </Field>
          <div className="flex gap-2 sm:col-span-2 xl:col-span-1">
            <Button type="submit" size="sm" icon={Filter} disabled={dateRangeInvalid}>Apply</Button>
            <Button size="sm" variant="secondary" icon={RotateCcw} onClick={reset}>Reset</Button>
          </div>
        </form>
      </Card>

      <Card padded={false} className="overflow-hidden" aria-label="PII access records">
        <div className="px-5 pt-5 pb-4 flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-base font-semibold text-fg">Access records</h2>
            <p className="text-sm text-muted">{data.totalItems.toLocaleString()} {hasFilters ? 'matching records' : 'records'} · append-only</p>
          </div>
          <Badge tone="primary">
            <FileLock2 className="w-3.5 h-3.5" aria-hidden="true" />
            Immutable ledger
          </Badge>
        </div>

        {error && rows.length > 0 && (
          <StaleDataNotice className="mx-5 mb-4" message={error} retrying={loading} onRetry={() => load(page, applied)} />
        )}

        <Table caption="PII access records">
          <THead>
            <tr>
              <TH>Time</TH>
              <TH>Operator</TH>
              <TH>Action</TH>
              <TH>Record</TH>
              <TH className="hidden lg:table-cell">Masked data</TH>
              <TH>Justification</TH>
              <TH className="hidden md:table-cell">Client IP</TH>
            </tr>
          </THead>
          <TBody>
            {showSkeleton &&
              [0, 1, 2, 3].map((i) => (
                <tr key={`sk-${i}`} aria-hidden="true">
                  {[0, 1, 2, 3, 4, 5, 6].map((j) => (
                    <TD key={j} className={j === 4 ? 'hidden lg:table-cell' : j === 6 ? 'hidden md:table-cell' : ''}>
                      <Skeleton className="h-4 w-24" />
                    </TD>
                  ))}
                </tr>
              ))}

            {!showSkeleton && rows.length === 0 && error && (
              <tr>
                <td colSpan={7}>
                  <ErrorState title="The PII audit log could not be loaded" message={error} onRetry={() => load(page, applied)} />
                </td>
              </tr>
            )}

            {!showSkeleton && rows.length === 0 && !error && (
              <tr>
                <td colSpan={7}>
                  <EmptyState
                    icon={FileLock2}
                    title={hasFilters ? 'No PII access recorded for these filters' : 'No PII access has been recorded yet'}
                    description="Each audited unmask from the Logs page appears here with the operator, time and justification."
                  />
                </td>
              </tr>
            )}

            {!showSkeleton &&
              rows.map((row) => (
                <TR key={row.id}>
                  <TD className="font-mono text-xs text-muted tabular whitespace-nowrap">{formatTime(row.timestamp)}</TD>
                  <TD className="whitespace-nowrap font-medium">@{row.operatorUsername}</TD>
                  <TD className="whitespace-nowrap"><Badge tone="warning">{actionLabel(row.action)}</Badge></TD>
                  <TD className="whitespace-nowrap">
                    <span className="font-mono text-sm">#{row.recordId ?? '—'}</span>
                    {row.resourceType && <span className="block text-xs text-muted">{String(row.resourceType).toLowerCase().replace(/_/g, ' ')}</span>}
                  </TD>
                  <TD className="hidden lg:table-cell">
                    <span className="block max-w-[16rem] truncate font-mono text-xs text-muted" title={row.maskedData}>{row.maskedData || '—'}</span>
                  </TD>
                  <TD>
                    <span className="block max-w-[22rem] min-w-[10rem] line-clamp-2 text-sm text-fg break-words" title={row.justification}>
                      {row.justification || '—'}
                    </span>
                  </TD>
                  <TD className="hidden md:table-cell font-mono text-xs text-muted whitespace-nowrap">{row.clientIp || '—'}</TD>
                </TR>
              ))}
          </TBody>
        </Table>

        <Pagination
          page={page}
          totalPages={data.totalPages}
          totalItems={data.totalItems}
          pageSize={AUDIT_PAGE_SIZE}
          itemLabel="records"
          disabled={loading}
          onPageChange={setPage}
        />
      </Card>
    </div>
  );
}
