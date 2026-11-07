import React from 'react';
import { Activity } from 'lucide-react';
import { cx } from '../ui';

/** Utilisation thresholds: healthy below 70 %, warning below 90 %, critical from 90 %. */
export function utilisationTone(value) {
  if (value >= 90) return { bar: 'bg-danger', text: 'text-danger', label: 'critical' };
  if (value >= 70) return { bar: 'bg-warning', text: 'text-warning', label: 'high' };
  return { bar: 'bg-success', text: 'text-fg', label: 'normal' };
}

const toPercent = (v) => {
  if (v === null || v === undefined || v === '') return null;
  const n = Number(v);
  if (!Number.isFinite(n)) return null;
  return Math.min(100, Math.max(0, n));
};

/** "just now", "5 min ago", "3 h ago", "2 d ago" — falls back to the raw value when unparseable. */
export function formatRelativeTime(value, now = Date.now()) {
  if (!value) return null;
  const t = new Date(value).getTime();
  if (!Number.isFinite(t)) return String(value);
  const seconds = Math.max(0, Math.round((now - t) / 1000));
  if (seconds < 45) return 'just now';
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  return `${Math.round(hours / 24)} d ago`;
}

const METRICS = [
  { key: 'cpuPercent', label: 'CPU' },
  { key: 'memoryPercent', label: 'Memory' },
  { key: 'diskPercent', label: 'Disk' },
];

/**
 * CPU / memory / disk utilisation pushed by the node's metrics agent (PUT /api/servers/{name}/metrics).
 * Each bar is an accessible meter; nodes that never reported show "No metrics yet".
 */
export default function NodeMetrics({ server, nodeName, compact = false }) {
  const values = METRICS.map((m) => ({ ...m, value: toPercent(server?.[m.key]) }));
  const hasAny = values.some((m) => m.value !== null);
  const updated = formatRelativeTime(server?.metricsUpdatedAt);

  if (!hasAny) {
    return (
      <p className="flex items-center gap-1.5 text-xs text-subtle">
        <Activity className="w-3.5 h-3.5" aria-hidden="true" />
        No metrics yet
      </p>
    );
  }

  return (
    <div className="space-y-2">
      <ul className={cx('grid gap-2', compact ? 'grid-cols-3' : 'grid-cols-1')}>
        {values.map((m) => {
          const tone = m.value === null ? null : utilisationTone(m.value);
          return (
            <li key={m.key} className="min-w-0">
              <div className="flex items-center justify-between text-xs mb-1">
                <span className="text-muted">{m.label}</span>
                <span className={cx('tabular font-medium', tone ? tone.text : 'text-subtle')}>
                  {m.value === null ? '—' : `${Math.round(m.value)}%`}
                </span>
              </div>
              <div
                className="h-1.5 rounded-full bg-surface-2 overflow-hidden"
                role="meter"
                aria-label={`${nodeName} ${m.label.toLowerCase()} utilisation`}
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={m.value === null ? undefined : Math.round(m.value)}
                aria-valuetext={m.value === null ? 'not reported' : `${Math.round(m.value)}% (${tone.label})`}
              >
                {m.value !== null && (
                  <div data-tone={tone.label} className={cx('h-full rounded-full', tone.bar)} style={{ width: `${Math.max(m.value, m.value > 0 ? 2 : 0)}%` }} />
                )}
              </div>
            </li>
          );
        })}
      </ul>
      {updated && <p className="text-xs text-subtle">Metrics updated {updated}</p>}
    </div>
  );
}
