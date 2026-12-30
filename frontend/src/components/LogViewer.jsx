import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Download } from 'lucide-react';
import { logsApi } from '../api/client';
import { useToast } from './Toast';
import { useAuth } from '../auth/AuthContext';
import { PERMISSIONS } from '../auth/permissions';
import { useTelemetry } from '../state/TelemetryProvider';
import { LOG_PAGE_SIZE } from '../hooks/useLogQuery';
import UnmaskModal from './UnmaskModal';
import LogFilters from './logs/LogFilters';
import LogTable from './logs/LogTable';
import LogDetailModal from './logs/LogDetailModal';
import { useLogExport } from './logs/useLogExport';
import { formatTotal } from './logs/logFormat';
import { Button, Card, CardHeader, ErrorState, Pagination, StaleDataNotice } from './ui';

export { formatLogTime } from './logs/logFormat';
export { CSV_EXPORT_MAX_ROWS, CSV_EXPORT_FILENAME } from './logs/useLogExport';
export { LOG_PAGE_SIZE };

/**
 * Log explorer: filter toolbar + paged table + log detail + audited unmask + masked CSV export.
 * Used by /logs and /servers with the same props contract. Composition only — the parts live in ./logs/.
 */
export default function LogViewer({
  logs = [],
  totalItems = 0,
  totalPages = 1,
  totalCapped = false,
  currentPage = 0,
  onPageChange = () => {},
  filters = {},
  onFilterChange = () => {},
  onSelectTx = () => {},
  loading = false,
  error = null,
  onRetry = null,
}) {
  const [selectedLog, setSelectedLog] = useState(null);
  const [unmaskTarget, setUnmaskTarget] = useState(null);
  const toast = useToast();
  const { can } = useAuth();
  const { servers } = useTelemetry();
  const canUnmask = can(PERMISSIONS.PII_DECRYPT);
  const canExport = can(PERMISSIONS.LOGS_EXPORT);
  const { exporting, exportCsv } = useLogExport(filters, toast);

  const safeLogs = Array.isArray(logs) ? logs : [];

  // The channels on offer change only when a node is reconfigured or a new one appears in the data, so this is
  // read once. If that call fails, the nodes the page already holds still carry their configured channels, so
  // the filter stays usable instead of disappearing.
  const [reportedChannels, setReportedChannels] = useState(null);
  useEffect(() => {
    let cancelled = false;
    logsApi
      .getChannels()
      .then((res) => {
        if (!cancelled && Array.isArray(res?.data)) setReportedChannels(res.data);
      })
      .catch(() => {
        if (!cancelled) setReportedChannels(null);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const currentChannel = filters?.channel || 'ALL';
  const channels = useMemo(() => {
    const known = new Set(reportedChannels || []);
    for (const server of Array.isArray(servers) ? servers : []) {
      if (server?.channel) known.add(server.channel);
    }
    // Keep a channel that is being filtered on, even if it is no longer configured anywhere
    if (currentChannel !== 'ALL') known.add(currentChannel);
    return Array.from(known).sort();
  }, [reportedChannels, servers, currentChannel]);
  const currentServer = filters?.serverName || 'ALL';
  const serverNames = useMemo(
    () =>
      Array.from(
        new Set([
          ...(Array.isArray(servers) ? servers : []).map((s) => s?.name || s?.serverName).filter(Boolean),
          ...(currentServer !== 'ALL' ? [currentServer] : []),
        ])
      ),
    [servers, currentServer]
  );

  // Stable callbacks so memoised rows are not re-rendered on every poll
  const openUnmask = useCallback(
    (log) => {
      if (!canUnmask) return;
      setSelectedLog(null);
      setUnmaskTarget(log);
    },
    [canUnmask]
  );

  return (
    <div className="space-y-4">
      <LogFilters filters={filters || {}} serverNames={serverNames} channels={channels} onFilterChange={onFilterChange} />

      <Card padded={false} className="overflow-hidden">
        <div className="px-5 pt-5">
          <CardHeader
            title="Log entries"
            description={`${formatTotal(totalItems, totalCapped)} records · customer data masked`}
            actions={
              canExport && (
                <Button
                  size="sm"
                  variant="secondary"
                  icon={Download}
                  loading={exporting}
                  disabled={safeLogs.length === 0}
                  onClick={exportCsv}
                  title="Download the current filtered logs (masked) as CSV"
                >
                  Export CSV
                </Button>
              )
            }
          />
        </div>

        {/* A failed refresh keeps the last good page on screen; with nothing loaded the table shows the error */}
        {error && safeLogs.length > 0 && <StaleDataNotice className="mx-5 mb-4" message={error} onRetry={onRetry} retrying={loading} />}

        {error && safeLogs.length === 0 && !loading ? (
          <ErrorState title="Logs could not be loaded" message={error} onRetry={onRetry} />
        ) : (
          <LogTable
            logs={safeLogs}
            loading={loading}
            canUnmask={canUnmask}
            onOpen={setSelectedLog}
            onUnmask={openUnmask}
            onSelectTx={onSelectTx}
          />
        )}

        <Pagination
          page={currentPage}
          totalPages={totalPages}
          totalItems={totalItems}
          totalCapped={totalCapped}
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
