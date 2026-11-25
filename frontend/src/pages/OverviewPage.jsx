import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  ScrollText,
  OctagonAlert,
  BellRing,
  TriangleAlert,
  ArrowLeftRight,
  Timer,
  Server,
  UploadCloud,
  ArrowRight,
  Activity,
  BarChart3,
  PieChart,
  ScrollText as LogsIcon,
} from 'lucide-react';
import {
  Button,
  Card,
  CardHeader,
  EmptyState,
  ErrorState,
  LevelBadge,
  LoadError,
  PageHeader,
  SegmentedControl,
  Skeleton,
  StatCard,
  Table,
  TBody,
  TD,
  TH,
  THead,
  TR,
} from '../components/ui';
import { LogTrendChart, OutcomeDonut, LatencySparkline } from '../components/charts';
import InfrastructureHealth from '../components/overview/InfrastructureHealth';
import UploadLogDialog from '../components/overview/UploadLogDialog';
import { useTelemetry, useVisiblePolling } from '../state/TelemetryProvider';
import { useLogQuery, DEFAULT_LOG_FILTERS } from '../hooks/useLogQuery';
import { useWorkspace } from '../layout/AppLayout';
import { useAuth } from '../auth/AuthContext';
import { PERMISSIONS } from '../auth/permissions';
import { logsApi, transactionsApi, getErrorMessage } from '../api/client';

export const RANGE_OPTIONS = [
  { value: '24h', label: '24h' },
  { value: '7d', label: '7d' },
  { value: '30d', label: '30d' },
];
export const SERIES_POLL_MS = 30_000;
const RECENT_FILTERS = Object.freeze({ ...DEFAULT_LOG_FILTERS });
const RECENT_LIMIT = 8;

const num = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
};
const fmt = (v) => num(v).toLocaleString();

function formatTime(ts) {
  if (!ts) return '—';
  const s = String(ts).replace('T', ' ');
  return s.length > 19 ? s.slice(0, 19) : s;
}

/** Loads both trend series for the selected range; ignores out-of-order responses. */
function useTrendSeries(range) {
  const { version } = useTelemetry();
  const [state, setState] = useState({ loading: true, logs: null, tx: null, error: null });
  const seq = useRef(0);

  const load = useCallback(
    async (silent) => {
      const current = ++seq.current;
      if (!silent) setState((s) => ({ ...s, loading: true }));
      const [logRes, txRes] = await Promise.allSettled([
        logsApi.getTimeseries(range),
        transactionsApi.getTimeseries(range),
      ]);
      if (current !== seq.current) return;
      const failure = logRes.status === 'rejected' ? logRes.reason : null;
      setState((s) => ({
        loading: false,
        logs: logRes.status === 'fulfilled' ? logRes.value?.data || null : silent ? s.logs : null,
        tx: txRes.status === 'fulfilled' ? txRes.value?.data || null : silent ? s.tx : null,
        // a failed background refresh keeps the series on screen without an error
        error: failure ? (silent && s.logs ? s.error : getErrorMessage(failure, 'The trend could not be loaded.')) : null,
      }));
    },
    [range]
  );

  useEffect(() => {
    load(false);
  }, [load]);

  useEffect(() => {
    if (version > 0) load(true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [version]);

  useVisiblePolling(() => load(true), SERIES_POLL_MS);

  const reload = useCallback(() => load(false), [load]);
  return { ...state, reload };
}

/** / — operations overview: KPIs, log volume trend, infrastructure health, outcomes, recent activity. */
export default function OverviewPage() {
  const { stats, txStats, servers, refreshAll, statsError, serversError } = useTelemetry();
  const telemetryError = statsError || serversError;
  const { openTrace } = useWorkspace();
  const { can } = useAuth();
  const canUpload = can(PERMISSIONS.SERVERS_MANAGE);
  const canAlerts = can(PERMISSIONS.ALERTS_MANAGE);

  const [range, setRange] = useState('24h');
  const [uploadOpen, setUploadOpen] = useState(false);
  const series = useTrendSeries(range);
  const recent = useLogQuery(RECENT_FILTERS, { size: RECENT_LIMIT });

  const nodeList = Array.isArray(servers) ? servers.filter(Boolean) : [];
  const onlineNodes = nodeList.filter((s) => (s.status || '').toUpperCase() === 'ONLINE').length;
  const totalTx = num(txStats?.totalTransactions);
  const successRate = totalTx > 0 ? ((num(txStats?.successCount) / totalTx) * 100).toFixed(1) : null;
  const errorsAndCritical = num(stats?.errorCount) + num(stats?.criticalCount);
  // null when no transaction with a measured latency started in the last 24 hours (not 0 ms)
  const avgLatency = txStats?.averageLatencyMs === null || txStats?.averageLatencyMs === undefined
    ? null : Math.round(num(txStats.averageLatencyMs) * 10) / 10;
  const rangeLabel = RANGE_OPTIONS.find((r) => r.value === range)?.label || range;

  return (
    <div className="space-y-6">
      <PageHeader
        description="Live health of Nib Bank's payment path: SuperApp, WSO2 ESB, EthSwitch and T24."
        actions={
          <>
            <SegmentedControl label="Time range" value={range} onChange={setRange} options={RANGE_OPTIONS} size="sm" />
            {canUpload && (
              <Button icon={UploadCloud} onClick={() => setUploadOpen(true)} disabled={nodeList.length === 0}>
                Upload log
              </Button>
            )}
          </>
        }
      />

      <LoadError
        error={telemetryError}
        hasData={Boolean(stats) || (Array.isArray(servers) && servers.length > 0)}
        onRetry={refreshAll}
        title="Dashboard data could not be loaded"
        className={stats ? '' : 'bg-surface border border-line rounded-2xl'}
      />

      {/* KPI row */}
      <section aria-label="Key indicators" className="grid grid-cols-1 min-[420px]:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-6 gap-4">
        <StatCard testId="kpi-total-logs" label="Total logs" value={fmt(stats?.totalLogs)} icon={ScrollText} tone="primary"
          footnote={`${fmt(stats?.onlineCount)} live · ${fmt(stats?.historicalCount)} historical`} />
        <StatCard testId="kpi-errors" label="Errors + critical" value={fmt(errorsAndCritical)} icon={OctagonAlert} tone="danger"
          footnote={`${fmt(stats?.criticalCount)} critical`} />
        {canAlerts ? (
          <StatCard testId="kpi-alerts" label="Active alerts" value={fmt(stats?.activeAlerts)} icon={BellRing} tone="critical"
            footnote={<Link to="/alerts" className="text-primary font-medium hover:underline underline-offset-2">Review alerts</Link>} />
        ) : (
          <StatCard testId="kpi-warnings" label="Warnings" value={fmt(stats?.warnCount)} icon={TriangleAlert} tone="warning"
            footnote="WARN-level events" />
        )}
        <StatCard testId="kpi-transactions" label="Transactions" value={fmt(totalTx)} icon={ArrowLeftRight} tone="success"
          footnote={successRate === null ? 'No transactions yet' : `${successRate}% success rate`} />
        <StatCard testId="kpi-latency" label="Avg latency" value={avgLatency === null ? '—' : `${avgLatency} ms`} icon={Timer} tone="info"
          footnote="End-to-end, last 24 h" />
        <StatCard testId="kpi-servers" label="Servers online" value={`${onlineNodes} / ${nodeList.length}`} icon={Server} tone="accent"
          footnote={onlineNodes === nodeList.length && nodeList.length > 0 ? 'All nodes healthy' : 'Check degraded nodes'} />
      </section>

      {/* Trend + infrastructure */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <Card className="lg:col-span-2 min-w-0">
          <CardHeader
            title="Log volume trend"
            description={`Events per ${series.logs?.bucket === 'DAY' ? 'day' : 'hour'} by level · last ${rangeLabel}`}
            icon={BarChart3}
          />
          {series.error && !series.logs ? (
            <ErrorState title="The log volume trend could not be loaded" message={series.error} onRetry={series.reload} retrying={series.loading} />
          ) : (
            <LogTrendChart points={series.logs?.points || []} bucket={series.logs?.bucket || (range === '24h' ? 'HOUR' : 'DAY')} loading={series.loading} />
          )}
        </Card>
        <InfrastructureHealth servers={nodeList} />
      </div>

      {/* Outcomes + recent activity */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <Card className="min-w-0">
          <CardHeader title="Transaction outcomes" description="Correlated multi-hop transactions" icon={PieChart} />
          <OutcomeDonut success={txStats?.successCount} failed={txStats?.failedCount} inProgress={txStats?.inProgressCount} />
          <div className="mt-5 pt-4 border-t border-line">
            {series.loading && !series.tx ? (
              <Skeleton className="h-16 w-full" />
            ) : (
              <LatencySparkline points={series.tx?.points || []} bucket={series.tx?.bucket || 'HOUR'} />
            )}
          </div>
        </Card>

        <Card className="lg:col-span-2 min-w-0" padded={false}>
          <div className="p-5 pb-0">
            <CardHeader
              title="Recent activity"
              description="Latest log events across all nodes (customer data masked)"
              icon={Activity}
              actions={
                <Link to="/logs" className="inline-flex items-center gap-1.5 text-sm font-medium text-primary hover:underline underline-offset-2">
                  View all logs
                  <ArrowRight className="w-4 h-4" aria-hidden="true" />
                </Link>
              }
            />
          </div>
          {recent.logs.length === 0 ? (
            recent.error && !recent.loading ? (
              <ErrorState title="Recent activity could not be loaded" message={recent.error} onRetry={recent.reload} />
            ) : recent.loading ? (
              <div className="p-5 space-y-3">
                {Array.from({ length: 4 }).map((_, i) => (
                  <Skeleton key={i} className="h-8 w-full" />
                ))}
              </div>
            ) : (
              <EmptyState icon={LogsIcon} title="No log events yet" description="Ingested logs will appear here in real time." />
            )
          ) : (
            <Table caption="Latest log events">
              <THead>
                <tr>
                  <TH>Time</TH>
                  <TH>Level</TH>
                  <TH>Server</TH>
                  <TH className="hidden md:table-cell">Service</TH>
                  <TH>Transaction</TH>
                  <TH className="hidden xl:table-cell">Message</TH>
                </tr>
              </THead>
              <TBody>
                {recent.logs.slice(0, RECENT_LIMIT).map((log) => (
                  <TR key={log.id}>
                    <TD className="font-mono text-xs text-muted whitespace-nowrap">{formatTime(log.timestamp)}</TD>
                    <TD><LevelBadge level={log.logLevel} /></TD>
                    <TD className="font-mono text-xs whitespace-nowrap">{log.serverName}</TD>
                    <TD className="hidden md:table-cell text-muted whitespace-nowrap">{log.serviceName}</TD>
                    <TD>
                      {log.transactionId && log.transactionId !== 'N/A' ? (
                        <button
                          type="button"
                          onClick={() => openTrace(log.transactionId)}
                          className="font-mono text-xs font-medium text-primary hover:underline underline-offset-2 cursor-pointer whitespace-nowrap"
                          title={`Trace ${log.transactionId}`}
                        >
                          {log.transactionId}
                        </button>
                      ) : (
                        <span className="text-subtle">—</span>
                      )}
                    </TD>
                    <TD className="hidden xl:table-cell max-w-[320px]">
                      <span className="block truncate text-muted" title={log.message}>{log.message}</span>
                    </TD>
                  </TR>
                ))}
              </TBody>
            </Table>
          )}
        </Card>
      </div>

      {uploadOpen && canUpload && (
        <UploadLogDialog servers={nodeList} onClose={() => setUploadOpen(false)} onUploaded={refreshAll} />
      )}
    </div>
  );
}
