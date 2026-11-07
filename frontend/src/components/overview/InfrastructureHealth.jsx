import React from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, Server } from 'lucide-react';
import { Card, CardHeader, EmptyState, StatusBadge, cx } from '../ui';
import { nodeName } from './UploadLogDialog';
import NodeMetrics from '../servers/NodeMetrics';

const hasMetrics = (s) => ['cpuPercent', 'memoryPercent', 'diskPercent'].some((k) => s?.[k] !== null && s?.[k] !== undefined && s?.[k] !== '');

const toNumber = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
};

/** Error share for a node (0..100). */
export function errorRate(server) {
  const total = toNumber(server?.totalLogCount);
  return total > 0 ? (toNumber(server?.errorLogCount) / total) * 100 : 0;
}

/** Bar colour for an error share: green under 1 %, orange under 5 %, red above. */
export function errorTone(rate) {
  if (rate >= 5) return 'bg-danger';
  if (rate >= 1) return 'bg-warning';
  return 'bg-success';
}

/** Overview side panel: one row per banking node (status, address, format, volume, error rate). */
export default function InfrastructureHealth({ servers = [] }) {
  const nodes = (Array.isArray(servers) ? servers : []).filter((s) => nodeName(s));
  const online = nodes.filter((s) => (s.status || '').toUpperCase() === 'ONLINE').length;

  return (
    <Card className="flex flex-col">
      <CardHeader
        title="Infrastructure health"
        description={nodes.length ? `${online} of ${nodes.length} nodes online` : 'No nodes registered'}
        icon={Server}
      />
      {nodes.length === 0 ? (
        <EmptyState icon={Server} title="No server nodes" description="Registered nodes will appear here." />
      ) : (
        <ul className="divide-y divide-line -mx-1">
          {nodes.map((s) => {
            const name = nodeName(s);
            const rate = errorRate(s);
            return (
              <li key={name} className="px-1 py-3 first:pt-0">
                <div className="flex items-start justify-between gap-3">
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-fg font-mono truncate">{name}</p>
                    <p className="text-xs text-muted truncate">
                      <span className="font-mono">{s.ipAddress || '—'}</span>
                      <span aria-hidden="true"> · </span>
                      {s.logFormat || 'UNKNOWN'}
                    </p>
                  </div>
                  <StatusBadge status={s.status} />
                </div>
                <div className="mt-2 flex items-center gap-3 text-xs text-muted">
                  <span className="tabular whitespace-nowrap">{toNumber(s.totalLogCount).toLocaleString()} logs</span>
                  <div
                    className="h-1.5 flex-1 rounded-full bg-surface-2 overflow-hidden"
                    role="meter"
                    aria-label={`${name} error rate`}
                    aria-valuemin={0}
                    aria-valuemax={100}
                    aria-valuenow={Number(rate.toFixed(1))}
                  >
                    <div className={cx('h-full rounded-full', errorTone(rate))} style={{ width: `${Math.min(100, Math.max(rate, rate > 0 ? 2 : 0))}%` }} />
                  </div>
                  <span className="tabular whitespace-nowrap w-12 text-right">{rate.toFixed(1)}%</span>
                </div>
                {hasMetrics(s) && (
                  <div className="mt-2">
                    <NodeMetrics server={s} nodeName={name} compact />
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
      <div className="mt-auto pt-4">
        <Link
          to="/servers"
          className="inline-flex items-center gap-1.5 text-sm font-medium text-primary hover:underline underline-offset-2"
        >
          Manage servers
          <ArrowRight className="w-4 h-4" aria-hidden="true" />
        </Link>
      </div>
    </Card>
  );
}
