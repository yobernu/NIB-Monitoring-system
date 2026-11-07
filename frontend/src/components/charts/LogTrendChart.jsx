import React, { useId, useMemo } from 'react';
import { ResponsiveContainer, BarChart, Bar, XAxis, YAxis, CartesianGrid, Tooltip, Legend } from 'recharts';
import { BarChart3 } from 'lucide-react';
import { EmptyState, Skeleton } from '../ui';
import { useChartColors, bucketLabel, bucketLongLabel, toNumber, formatCount } from './chartUtils';

const SERIES = [
  { key: 'info', label: 'Info', color: 'info' },
  { key: 'warn', label: 'Warning', color: 'warning' },
  { key: 'error', label: 'Error', color: 'danger' },
  { key: 'critical', label: 'Critical', color: 'critical' },
];

function TrendTooltip({ active, payload, label }) {
  if (!active || !payload?.length) return null;
  const total = payload.reduce((sum, p) => sum + toNumber(p.value), 0);
  return (
    <div className="rounded-xl border border-line bg-surface px-3 py-2 text-xs shadow-pop">
      <p className="font-semibold text-fg mb-1">{payload[0]?.payload?.longLabel || label}</p>
      {payload.map((p) => (
        <p key={p.dataKey} className="flex items-center justify-between gap-4 text-muted">
          <span className="inline-flex items-center gap-1.5">
            <span className="h-2 w-2 rounded-full" style={{ background: p.color }} aria-hidden="true" />
            {p.name}
          </span>
          <span className="font-medium text-fg tabular">{formatCount(p.value)}</span>
        </p>
      ))}
      <p className="mt-1 pt-1 border-t border-line flex justify-between text-fg font-medium tabular">
        <span>Total</span>
        <span>{formatCount(total)}</span>
      </p>
    </div>
  );
}

/**
 * Stacked bar chart of log volume per bucket, split by level (INFO / WARN / ERROR / CRITICAL).
 * points: [{ bucketStart, info, warn, error, critical, total }] (oldest first).
 */
export default function LogTrendChart({ points = [], bucket = 'HOUR', loading = false, height = 280 }) {
  const colors = useChartColors();
  const titleId = useId();

  const data = useMemo(
    () =>
      (Array.isArray(points) ? points : []).map((p) => ({
        label: bucketLabel(p.bucketStart, bucket),
        longLabel: bucketLongLabel(p.bucketStart, bucket),
        info: toNumber(p.info),
        warn: toNumber(p.warn),
        error: toNumber(p.error),
        critical: toNumber(p.critical),
        total: toNumber(p.total) || toNumber(p.info) + toNumber(p.warn) + toNumber(p.error) + toNumber(p.critical),
      })),
    [points, bucket]
  );

  const grandTotal = data.reduce((sum, d) => sum + d.total, 0);

  if (loading && data.length === 0) {
    return (
      <div role="status" aria-busy="true" aria-label="Loading log volume" style={{ height }}>
        <Skeleton className="h-full w-full rounded-xl" />
      </div>
    );
  }

  if (grandTotal === 0) {
    return <EmptyState icon={BarChart3} title="No activity in this range" description="No log events were ingested in the selected time range." />;
  }

  return (
    <figure aria-labelledby={titleId} className="m-0">
      <figcaption id={titleId} className="sr-only">
        Log volume by level, {formatCount(grandTotal)} events in total
      </figcaption>
      <div style={{ height }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={data} margin={{ top: 8, right: 8, bottom: 0, left: -12 }} barCategoryGap="22%">
            <CartesianGrid vertical={false} stroke={colors.line} strokeDasharray="3 3" />
            <XAxis dataKey="label" tickLine={false} axisLine={false} tick={{ fill: colors.muted, fontSize: 12 }} minTickGap={16} />
            <YAxis allowDecimals={false} tickLine={false} axisLine={false} tick={{ fill: colors.muted, fontSize: 12 }} width={48} />
            <Tooltip cursor={{ fill: colors.line, opacity: 0.4 }} content={<TrendTooltip />} />
            <Legend
              verticalAlign="top"
              align="right"
              iconType="circle"
              iconSize={8}
              wrapperStyle={{ fontSize: 12, paddingBottom: 8, color: colors.muted }}
            />
            {SERIES.map((s, i) => (
              <Bar
                key={s.key}
                dataKey={s.key}
                name={s.label}
                stackId="levels"
                fill={colors[s.color]}
                radius={i === SERIES.length - 1 ? [4, 4, 0, 0] : [0, 0, 0, 0]}
                isAnimationActive={false}
              />
            ))}
          </BarChart>
        </ResponsiveContainer>
      </div>
      <table className="sr-only">
        <caption>Log events per {bucket === 'HOUR' ? 'hour' : 'day'}</caption>
        <thead>
          <tr>
            <th scope="col">Period</th>
            {SERIES.map((s) => (
              <th key={s.key} scope="col">{s.label}</th>
            ))}
            <th scope="col">Total</th>
          </tr>
        </thead>
        <tbody>
          {data.map((d) => (
            <tr key={d.longLabel}>
              <th scope="row">{d.longLabel}</th>
              <td>{d.info}</td>
              <td>{d.warn}</td>
              <td>{d.error}</td>
              <td>{d.critical}</td>
              <td>{d.total}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </figure>
  );
}
