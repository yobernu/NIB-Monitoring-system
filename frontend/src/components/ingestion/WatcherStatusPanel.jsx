import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Activity, AlertTriangle, FolderInput, HardDrive, RefreshCw, Workflow } from 'lucide-react';
import { ingestionApi, getErrorMessage } from '../../api/client';
import { useVisiblePolling } from '../../state/TelemetryProvider';
import { formatRelativeTime } from '../servers/NodeMetrics';
import { Badge, Card, CardHeader, ErrorState, IconButton, Skeleton, StaleDataNotice, StatCard, Table, TBody, TD, TH, THead, TR } from '../ui';
import { formatBytes, formatCount } from './jobModel';

export const STATUS_POLL_INTERVAL_MS = 10_000;

const UNROUTED = '_unrouted';

/** Health of the folder data path (GET /api/ingestion/status): scans, workers, disks and each node's deliveries. */
export default function WatcherStatusPanel({ onSelectNode, refreshKey = 0 }) {
  const [status, setStatus] = useState(null);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);
  const seq = useRef(0);

  const load = useCallback(async (silent = false) => {
    const mine = ++seq.current;
    if (!silent) setLoading(true);
    try {
      const res = await ingestionApi.getStatus();
      if (mine !== seq.current) return;
      setStatus(res?.data || null);
      setError(null);
    } catch (err) {
      if (mine !== seq.current) return;
      setError(getErrorMessage(err, 'The ingestion status could not be loaded.'));
    } finally {
      if (mine === seq.current && !silent) setLoading(false);
    }
  }, []);

  useEffect(() => {
    load(false);
  }, [load, refreshKey]);
  useVisiblePolling(() => load(true), STATUS_POLL_INTERVAL_MS, true);

  if (!status) {
    return error ? (
      <Card><ErrorState title="Ingestion status unavailable" message={error} onRetry={() => load(false)} retrying={loading} /></Card>
    ) : (
      <div role="status" aria-label="Loading ingestion status" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {[0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-28 rounded-2xl" />)}
      </div>
    );
  }

  const watcher = status.watcher || {};
  const workers = status.workers || {};
  const disks = Array.isArray(status.disks) ? status.disks : [];
  const nodes = Array.isArray(status.nodes) ? status.nodes : [];
  const lowDisks = disks.filter((d) => d.low);
  const unrouted = status.unrouted || {};
  const attention = nodes.filter((n) => n.silent || n.failed24h > 0 || n.rejected24h > 0 || n.stuckFiles > 0).length;

  return (
    <div className="space-y-4">
      {error && <StaleDataNotice message={error} onRetry={() => load(false)} retrying={loading} />}
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard
          label="Folder watcher"
          icon={Activity}
          tone={watcher.problem ? 'danger' : 'success'}
          value={watcher.problem ? 'Problem' : watcher.lastScanAt ? 'Scanning' : 'Starting'}
          footnote={watcher.problem || (watcher.lastScanAt ? `Last scan ${formatRelativeTime(watcher.lastScanAt)}` : 'No scan yet')}
        />
        <StatCard
          label="Ingestion workers"
          icon={Workflow}
          tone={workers.available === false ? 'danger' : 'primary'}
          value={`${formatCount(workers.busy)} / ${formatCount(workers.total)} busy`}
          footnote="At most one file per node at a time"
        />
        <StatCard
          label="Free disk"
          icon={HardDrive}
          tone={lowDisks.length ? 'danger' : 'success'}
          value={lowDisks.length ? `${lowDisks.length} low` : 'OK'}
          footnote={disks.map((d) => `${d.name}: ${d.freeBytes === null || d.freeBytes === undefined ? d.problem || 'n/a' : formatBytes(d.freeBytes)}`).join(' · ')}
        />
        <StatCard
          label="Unattributed files"
          icon={FolderInput}
          tone={unrouted.waitingFiles || unrouted.rejected24h ? 'warning' : 'success'}
          value={formatCount(unrouted.rejected24h)}
          footnote={`rejected in 24 h · ${formatCount(unrouted.waitingFiles)} waiting`}
          onClick={onSelectNode ? () => onSelectNode(UNROUTED) : undefined}
        />
      </div>

      <Card padded={false} className="overflow-hidden">
        <div className="px-5 pt-5">
          <CardHeader
            title="Deliveries per node"
            description={attention ? `${attention} node(s) need attention` : 'Files waiting in the drop folders, work in progress and the last 24 hours'}
            icon={attention ? AlertTriangle : FolderInput}
            actions={<IconButton icon={RefreshCw} label="Refresh ingestion status" variant="secondary" size="sm" onClick={() => load(false)} disabled={loading} />}
          />
        </div>
        <Table caption="Deliveries per node">
          <THead>
            <tr>
              <TH>Node</TH>
              <TH align="right">Waiting</TH>
              <TH align="right">In progress</TH>
              <TH align="right">Done 24 h</TH>
              <TH align="right">Failed / rejected 24 h</TH>
              <TH className="hidden md:table-cell">Last delivery</TH>
            </tr>
          </THead>
          <TBody>
            {nodes.map((n) => (
              <TR key={n.name} onClick={onSelectNode ? () => onSelectNode(n.name) : undefined} label={`Show ingestion jobs of ${n.name}`}>
                <TD>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-xs text-fg">{n.name}</span>
                    {n.silent && <Badge tone="danger" dot>Silent</Badge>}
                    {n.stuckFiles > 0 && <Badge tone="warning">{n.stuckFiles} stuck</Badge>}
                  </div>
                </TD>
                <TD align="right" className="tabular whitespace-nowrap">
                  {formatCount(n.waitingFiles)}
                  {n.waitingFiles > 0 && <span className="block text-xs text-muted">{formatBytes(n.waitingBytes)}</span>}
                </TD>
                <TD align="right" className="tabular">
                  {formatCount((n.queued || 0) + (n.running || 0) + (n.retrying || 0))}
                  {n.retrying > 0 && <span className="block text-xs text-warning">{n.retrying} retrying</span>}
                </TD>
                <TD align="right" className="tabular">
                  {formatCount(n.completed24h)}
                  {n.duplicates24h > 0 && <span className="block text-xs text-muted">{n.duplicates24h} duplicate</span>}
                </TD>
                <TD align="right" className={`tabular ${n.failed24h || n.rejected24h ? 'text-danger font-medium' : ''}`}>
                  {formatCount(n.failed24h)} / {formatCount(n.rejected24h)}
                </TD>
                <TD className="hidden md:table-cell text-xs text-muted whitespace-nowrap">
                  {n.lastFileReceivedAt ? formatRelativeTime(n.lastFileReceivedAt) : 'never'}
                  {n.expectedIntervalMinutes ? <span className="block">expected every {n.expectedIntervalMinutes} min</span> : null}
                </TD>
              </TR>
            ))}
          </TBody>
        </Table>
      </Card>
    </div>
  );
}
