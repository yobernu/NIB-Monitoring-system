import React, { useState } from 'react';
import { Check, Copy, Download, FileSearch, KeyRound, Radio, History } from 'lucide-react';
import { logsApi, getErrorMessage } from '../api/client';
import { useToast } from './Toast';
import { useAuth } from '../auth/AuthContext';
import { PERMISSIONS } from '../auth/permissions';
import { useTelemetry } from '../state/TelemetryProvider';
import { toLogParams } from '../hooks/useLogQuery';
import UnmaskModal from './UnmaskModal';
import Modal from './Modal';
import {
  Badge,
  Button,
  Card,
  CardHeader,
  EmptyState,
  IconButton,
  LevelBadge,
  Pagination,
  SearchInput,
  SegmentedControl,
  Select,
  Skeleton,
  Switch,
  Table,
  TBody,
  TD,
  TH,
  THead,
  TR,
  cx,
} from './ui';

/** Server-side cap for one export (nib.export.max-rows); the API flags truncation with X-Export-Truncated. */
export const CSV_EXPORT_MAX_ROWS = 10000;
export const CSV_EXPORT_FILENAME = 'nib_monitor_logs.csv';
export const LOG_PAGE_SIZE = 20;

const MODE_OPTIONS = [
  { value: 'ALL', label: 'All' },
  { value: 'ONLINE', label: 'Online' },
  { value: 'HISTORY', label: 'History' },
];

const LEVEL_OPTIONS = [
  { value: 'ALL', label: 'All levels' },
  { value: 'INFO', label: 'INFO' },
  { value: 'WARN', label: 'WARN' },
  { value: 'ERROR', label: 'ERROR' },
  { value: 'CRITICAL', label: 'CRITICAL' },
];

export function formatLogTime(timestamp) {
  return timestamp ? String(timestamp).replace('T', ' ').substring(0, 23) : '—';
}

/** Reads the X-Export-Truncated response header (axios lower-cases header names). */
function isTruncated(res) {
  const headers = res?.headers;
  const value = typeof headers?.get === 'function' ? headers.get('x-export-truncated') : headers?.['x-export-truncated'];
  return String(value ?? '').toLowerCase() === 'true';
}

function readBlobText(blob) {
  if (typeof blob.text === 'function') return blob.text();
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result ?? ''));
    reader.onerror = () => reject(reader.error);
    reader.readAsText(blob);
  });
}

/** Error bodies of blob requests arrive as a Blob; decode the standard JSON error before formatting it. */
async function exportErrorMessage(err) {
  const data = err?.response?.data;
  if (data instanceof Blob) {
    try {
      const parsed = JSON.parse(await readBlobText(data));
      return getErrorMessage({ ...err, response: { ...err.response, data: parsed } });
    } catch {
      return getErrorMessage({ ...err, response: { ...err.response, data: null } });
    }
  }
  return getErrorMessage(err);
}

function hasMaskedPii(log) {
  return Boolean(log?.accountNumber || log?.phoneNumber);
}

function ModeBadge({ online }) {
  return online ? (
    <Badge tone="success">
      <Radio className="w-3 h-3" aria-hidden="true" />
      Online
    </Badge>
  ) : (
    <Badge tone="neutral">
      <History className="w-3 h-3" aria-hidden="true" />
      History
    </Badge>
  );
}

/** Masked customer identifiers as delivered by the API (never unmasked here). */
function MaskedCustomer({ log }) {
  if (!hasMaskedPii(log)) return <span className="text-subtle">—</span>;
  return (
    <div className="font-mono text-xs leading-5 tabular whitespace-nowrap">
      {log.accountNumber && <div>Acc: {log.accountNumber}</div>}
      {log.phoneNumber && <div className="text-muted">Ph: {log.phoneNumber}</div>}
    </div>
  );
}

function CopyButton({ text, label }) {
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    if (!text) return;
    try {
      await navigator.clipboard?.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      // clipboard unavailable (insecure context / permissions) — nothing to do
    }
  };
  return (
    <Button size="xs" variant="ghost" icon={copied ? Check : Copy} onClick={copy} aria-label={label}>
      {copied ? 'Copied' : 'Copy'}
    </Button>
  );
}

function DetailRow({ label, children }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs font-medium text-muted">{label}</dt>
      <dd className="mt-1 text-sm text-fg break-words">{children}</dd>
    </div>
  );
}

function LogDetailModal({ log, onClose, onSelectTx, canUnmask, onUnmask }) {
  return (
    <Modal
      title={`Log entry #${log.id}`}
      onClose={onClose}
      maxWidth="max-w-2xl"
      footer={<Button variant="secondary" onClick={onClose}>Close</Button>}
    >
      <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-4">
        <DetailRow label="Timestamp">
          <span className="font-mono tabular">{formatLogTime(log.timestamp)}</span>
        </DetailRow>
        <DetailRow label="Level">
          <LevelBadge level={log.logLevel} />
        </DetailRow>
        <DetailRow label="Server">
          <span className="font-mono">{log.serverName || '—'}</span>
          {log.serverIp && <span className="ml-2 text-xs text-muted font-mono">{log.serverIp}</span>}
        </DetailRow>
        <DetailRow label="Service">{log.serviceName || '—'}</DetailRow>
        <DetailRow label="Transaction">
          {log.transactionId ? (
            <button
              type="button"
              onClick={() => {
                onClose();
                onSelectTx(log.transactionId);
              }}
              className="font-mono text-primary hover:underline underline-offset-2 cursor-pointer"
            >
              {log.transactionId}
            </button>
          ) : (
            <span className="text-subtle">—</span>
          )}
        </DetailRow>
        <DetailRow label="Mode">
          <ModeBadge online={log.isOnline} />
        </DetailRow>
        <DetailRow label="Customer (masked)">
          <div className="flex items-center gap-2">
            <MaskedCustomer log={log} />
            {canUnmask && hasMaskedPii(log) && (
              <Button size="xs" variant="soft" icon={KeyRound} onClick={() => onUnmask(log)}>
                Unmask
              </Button>
            )}
          </div>
        </DetailRow>
      </dl>

      <div className="mt-6 space-y-4">
        <section>
          <div className="flex items-center justify-between mb-1.5">
            <h3 className="text-xs font-medium text-muted">Message</h3>
            <CopyButton text={log.message} label="Copy message" />
          </div>
          <p className="rounded-xl bg-surface-2 border border-line p-3 text-sm text-fg break-words">{log.message || '—'}</p>
        </section>
        {log.exceptionDetails && (
          <section>
            <div className="flex items-center justify-between mb-1.5">
              <h3 className="text-xs font-medium text-muted">Exception</h3>
              <CopyButton text={log.exceptionDetails} label="Copy exception" />
            </div>
            <pre className="rounded-xl bg-danger-soft border border-danger/20 p-3 text-xs text-danger font-mono whitespace-pre-wrap break-words">
              {log.exceptionDetails}
            </pre>
          </section>
        )}
        {log.rawLog && log.rawLog !== log.message && (
          <section>
            <div className="flex items-center justify-between mb-1.5">
              <h3 className="text-xs font-medium text-muted">Raw log line (masked)</h3>
              <CopyButton text={log.rawLog} label="Copy raw log" />
            </div>
            <pre className="rounded-xl bg-surface-2 border border-line p-3 text-xs text-fg font-mono whitespace-pre-wrap break-all max-h-60 overflow-y-auto scroll-thin">
              {log.rawLog}
            </pre>
          </section>
        )}
      </div>
    </Modal>
  );
}

/**
 * Log explorer: filter toolbar + paged table + log detail + audited unmask + masked CSV export.
 * Used by /logs and /servers with the same props contract.
 */
export default function LogViewer({
  logs = [],
  totalItems = 0,
  totalPages = 1,
  currentPage = 0,
  onPageChange = () => {},
  filters = {},
  onFilterChange = () => {},
  onSelectTx = () => {},
  loading = false,
}) {
  const [selectedLog, setSelectedLog] = useState(null);
  const [unmaskTarget, setUnmaskTarget] = useState(null);
  const [exporting, setExporting] = useState(false);
  const toast = useToast();
  const { can } = useAuth();
  const { servers } = useTelemetry();
  const canUnmask = can(PERMISSIONS.PII_DECRYPT);
  const canExport = can(PERMISSIONS.LOGS_EXPORT);

  const safeLogs = Array.isArray(logs) ? logs : [];
  const currentServer = filters?.serverName || 'ALL';
  const serverNames = Array.from(
    new Set([
      ...(Array.isArray(servers) ? servers : []).map((s) => s?.name || s?.serverName).filter(Boolean),
      ...(currentServer !== 'ALL' ? [currentServer] : []),
    ])
  );

  const openUnmask = (log) => {
    if (!canUnmask) return;
    setSelectedLog(null);
    setUnmaskTarget(log);
  };

  const handleExportCSV = async () => {
    if (!canExport || exporting) return;
    setExporting(true);
    try {
      // The backend builds the CSV (masked PII, formula escaping, BOM) for the exact filters on screen
      const params = toLogParams(filters || {}, 0);
      delete params.page;
      delete params.size;
      const res = await logsApi.exportCsv(params);
      const blob = res?.data instanceof Blob ? res.data : new Blob([res?.data ?? ''], { type: 'text/csv;charset=utf-8' });
      const url = URL.createObjectURL(blob);
      try {
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = CSV_EXPORT_FILENAME;
        anchor.rel = 'noopener';
        document.body.appendChild(anchor);
        anchor.click();
        document.body.removeChild(anchor);
      } finally {
        URL.revokeObjectURL(url);
      }
      if (isTruncated(res)) {
        toast.info(`Export capped at ${CSV_EXPORT_MAX_ROWS.toLocaleString()} rows — narrow the filters to export the rest.`);
      } else {
        toast.success(`Exported masked logs to ${CSV_EXPORT_FILENAME}.`);
      }
    } catch (err) {
      toast.error('CSV export failed: ' + (await exportErrorMessage(err)));
    } finally {
      setExporting(false);
    }
  };

  const showSkeleton = loading && safeLogs.length === 0;

  return (
    <div className="space-y-4">
      {/* Filter toolbar */}
      <Card padded={false} className="p-4">
        <div className="flex flex-wrap items-center gap-3">
          <SegmentedControl
            label="Mode"
            value={filters?.mode || 'ALL'}
            onChange={(v) => onFilterChange('mode', v)}
            options={MODE_OPTIONS}
          />
          <Switch
            label="Business transactions only"
            checked={!!filters?.businessOnly}
            onChange={(checked) => onFilterChange('businessOnly', checked)}
          />
          <div className="flex flex-1 flex-wrap items-center gap-3 min-w-0 lg:justify-end">
            <Select
              aria-label="Server"
              size="sm"
              className="w-full sm:w-52"
              value={currentServer}
              onChange={(e) => onFilterChange('serverName', e.target.value)}
            >
              <option value="ALL">All servers</option>
              {serverNames.map((name) => (
                <option key={name} value={name}>{name}</option>
              ))}
            </Select>
            <Select
              aria-label="Level"
              size="sm"
              className="w-full sm:w-36"
              value={filters?.logLevel || 'ALL'}
              onChange={(e) => onFilterChange('logLevel', e.target.value)}
            >
              {LEVEL_OPTIONS.map((o) => (
                <option key={o.value} value={o.value}>{o.label}</option>
              ))}
            </Select>
            <SearchInput
              aria-label="Search logs"
              size="sm"
              className="w-full sm:w-64"
              placeholder="Search logs / TxID..."
              value={filters?.search || ''}
              maxLength={200}
              onChange={(e) => onFilterChange('search', e.target.value)}
            />
          </div>
        </div>
      </Card>

      {/* Log table */}
      <Card padded={false} className="overflow-hidden">
        <div className="px-5 pt-5">
          <CardHeader
            title="Log entries"
            description={`${(Number(totalItems) || 0).toLocaleString()} records · customer data masked`}
            actions={
              canExport && (
                <Button
                  size="sm"
                  variant="secondary"
                  icon={Download}
                  loading={exporting}
                  disabled={safeLogs.length === 0}
                  onClick={handleExportCSV}
                  title="Download the current filtered logs (max 100, masked) as CSV"
                >
                  Export CSV
                </Button>
              )
            }
          />
        </div>

        <Table caption="Log entries" className={cx(loading && safeLogs.length > 0 && 'opacity-70 transition-opacity')}>
          <THead>
            <tr>
              <TH>Time</TH>
              <TH>Level</TH>
              <TH>Service / server</TH>
              <TH>Transaction</TH>
              <TH>Customer</TH>
              <TH>Message</TH>
              <TH className="hidden 2xl:table-cell">Mode</TH>
            </tr>
          </THead>
          <TBody>
            {showSkeleton &&
              Array.from({ length: 6 }).map((_, i) => (
                <tr key={`sk-${i}`} aria-hidden="true">
                  {Array.from({ length: 7 }).map((__, j) => (
                    <TD key={j}><Skeleton className="h-4 w-full max-w-[140px]" /></TD>
                  ))}
                </tr>
              ))}

            {!showSkeleton && safeLogs.length === 0 && (
              <tr>
                <td colSpan={8}>
                  <EmptyState
                    icon={FileSearch}
                    title="No log entries match these filters"
                    description="Try another mode, server, level or search term."
                  />
                </td>
              </tr>
            )}

            {!showSkeleton &&
              safeLogs.map((log) => (
                <TR key={log.id} onClick={() => setSelectedLog(log)}>
                  <TD className="font-mono text-xs text-muted tabular whitespace-nowrap">{formatLogTime(log.timestamp)}</TD>
                  <TD><LevelBadge level={log.logLevel} /></TD>
                  <TD className="whitespace-nowrap">
                    <span className="block max-w-[11rem] truncate" title={log.serviceName}>{log.serviceName || '—'}</span>
                    <span className="block font-mono text-xs text-muted">{log.serverName || '—'}</span>
                  </TD>
                  <TD className="whitespace-nowrap">
                    {log.transactionId ? (
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onSelectTx(log.transactionId);
                        }}
                        title="Trace this transaction across all hops"
                        className="font-mono text-xs font-medium text-primary hover:underline underline-offset-2 cursor-pointer"
                      >
                        {log.transactionId}
                      </button>
                    ) : (
                      <span className="text-subtle">—</span>
                    )}
                  </TD>
                  <TD>
                    <div className="flex items-center gap-1.5">
                      <MaskedCustomer log={log} />
                      {canUnmask && hasMaskedPii(log) && (
                        <IconButton
                          icon={KeyRound}
                          size="sm"
                          variant="soft"
                          label="Unmask customer PII"
                          onClick={(e) => {
                            e.stopPropagation();
                            openUnmask(log);
                          }}
                        />
                      )}
                    </div>
                  </TD>
                  <TD>
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        setSelectedLog(log);
                      }}
                      title={log.message}
                      className="block max-w-[15rem] xl:max-w-[18rem] 2xl:max-w-[26rem] truncate text-left text-fg hover:text-primary cursor-pointer"
                    >
                      {log.message || '—'}
                    </button>
                  </TD>
                  <TD className="hidden 2xl:table-cell"><ModeBadge online={log.isOnline} /></TD>
                </TR>
              ))}
          </TBody>
        </Table>

        <Pagination
          page={currentPage}
          totalPages={totalPages}
          totalItems={totalItems}
          pageSize={LOG_PAGE_SIZE}
          onPageChange={onPageChange}
          itemLabel="logs"
          disabled={loading}
        />
      </Card>

      {selectedLog && (
        <LogDetailModal
          log={selectedLog}
          onClose={() => setSelectedLog(null)}
          onSelectTx={onSelectTx}
          canUnmask={canUnmask}
          onUnmask={openUnmask}
        />
      )}

      {unmaskTarget && canUnmask && <UnmaskModal logEntry={unmaskTarget} onClose={() => setUnmaskTarget(null)} />}
    </div>
  );
}
