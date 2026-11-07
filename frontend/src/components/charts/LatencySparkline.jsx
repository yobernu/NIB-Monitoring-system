import React, { useId, useMemo } from 'react';
import { ResponsiveContainer, AreaChart, Area, Tooltip, XAxis } from 'recharts';
import { useChartColors, bucketLabel, bucketLongLabel, toNumber } from './chartUtils';

/**
 * Small area chart of average end-to-end transaction latency per bucket.
 * points: [{ bucketStart, avgLatencyMs, total }]. Buckets without transactions are skipped.
 */
export default function LatencySparkline({ points = [], bucket = 'HOUR', height = 72 }) {
  const colors = useChartColors();
  const gradientId = useId().replace(/:/g, '');
  const titleId = useId();

  const data = useMemo(
    () =>
      (Array.isArray(points) ? points : [])
        .filter((p) => toNumber(p.total) > 0 || toNumber(p.avgLatencyMs) > 0)
        .map((p) => ({
          label: bucketLabel(p.bucketStart, bucket),
          longLabel: bucketLongLabel(p.bucketStart, bucket),
          latency: Math.round(toNumber(p.avgLatencyMs) * 10) / 10,
        })),
    [points, bucket]
  );

  if (data.length === 0) {
    return <p className="text-sm text-muted">No latency samples in this range.</p>;
  }

  const peak = Math.max(...data.map((d) => d.latency));
  const latest = data[data.length - 1].latency;

  return (
    <figure aria-labelledby={titleId} className="m-0">
      <figcaption id={titleId} className="flex items-baseline justify-between text-xs text-muted mb-1">
        <span>Avg latency trend</span>
        <span>
          latest <span className="text-fg font-medium tabular">{latest} ms</span> · peak{' '}
          <span className="text-fg font-medium tabular">{peak} ms</span>
        </span>
      </figcaption>
      <div style={{ height }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <AreaChart data={data} margin={{ top: 4, right: 0, bottom: 0, left: 0 }}>
            <defs>
              <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor={colors.primary} stopOpacity={0.28} />
                <stop offset="100%" stopColor={colors.primary} stopOpacity={0} />
              </linearGradient>
            </defs>
            <XAxis dataKey="label" hide />
            <Tooltip
              formatter={(v) => [`${v} ms`, 'Avg latency']}
              labelFormatter={(_, payload) => payload?.[0]?.payload?.longLabel || ''}
              contentStyle={{ borderRadius: 12, border: `1px solid ${colors.line}`, background: colors.surface, color: colors.fg, fontSize: 12 }}
            />
            <Area
              type="monotone"
              dataKey="latency"
              stroke={colors.primary}
              strokeWidth={2}
              fill={`url(#${gradientId})`}
              isAnimationActive={false}
            />
          </AreaChart>
        </ResponsiveContainer>
      </div>
    </figure>
  );
}
