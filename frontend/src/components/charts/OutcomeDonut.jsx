import React, { useId } from 'react';
import { ResponsiveContainer, PieChart, Pie, Cell, Tooltip } from 'recharts';
import { PieChart as PieIcon } from 'lucide-react';
import { EmptyState } from '../ui';
import { useChartColors, toNumber, formatCount } from './chartUtils';

/**
 * Donut of transaction outcomes (success / failed / in progress) with a centred total and a
 * legend listing counts and shares.
 */
export default function OutcomeDonut({ success = 0, failed = 0, inProgress = 0, size = 168 }) {
  const colors = useChartColors();
  const titleId = useId();
  const slices = [
    { key: 'success', label: 'Successful', value: toNumber(success), color: colors.success, dot: 'bg-success' },
    { key: 'failed', label: 'Failed', value: toNumber(failed), color: colors.danger, dot: 'bg-danger' },
    { key: 'inProgress', label: 'In progress', value: toNumber(inProgress), color: colors.info, dot: 'bg-info' },
  ];
  const total = slices.reduce((s, x) => s + x.value, 0);
  const pct = (v) => (total > 0 ? `${((v / total) * 100).toFixed(1)}%` : '0%');

  if (total === 0) {
    return <EmptyState icon={PieIcon} title="No transactions yet" description="Correlated transactions will appear here." />;
  }

  return (
    <figure aria-labelledby={titleId} className="m-0 flex flex-col sm:flex-row lg:flex-col 2xl:flex-row items-center gap-5">
      <figcaption id={titleId} className="sr-only">
        Transaction outcomes: {slices.map((s) => `${s.label} ${s.value} (${pct(s.value)})`).join(', ')}
      </figcaption>
      <div className="relative shrink-0" style={{ width: size, height: size }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <PieChart>
            <Pie
              data={slices.filter((s) => s.value > 0)}
              dataKey="value"
              nameKey="label"
              innerRadius="68%"
              outerRadius="100%"
              paddingAngle={2}
              stroke="none"
              isAnimationActive={false}
            >
              {slices
                .filter((s) => s.value > 0)
                .map((s) => (
                  <Cell key={s.key} fill={s.color} />
                ))}
            </Pie>
            <Tooltip
              formatter={(value, name) => [formatCount(value), name]}
              contentStyle={{ borderRadius: 12, border: `1px solid ${colors.line}`, background: colors.surface, color: colors.fg, fontSize: 12 }}
            />
          </PieChart>
        </ResponsiveContainer>
        <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center">
          <span className="text-xl font-semibold text-fg tabular">{formatCount(total)}</span>
          <span className="text-xs text-muted">transactions</span>
        </div>
      </div>
      <ul className="w-full space-y-2.5 text-sm">
        {slices.map((s) => (
          <li key={s.key} className="flex items-center justify-between gap-3">
            <span className="inline-flex items-center gap-2 text-muted whitespace-nowrap">
              <span className={`h-2.5 w-2.5 rounded-full ${s.dot}`} aria-hidden="true" />
              {s.label}
            </span>
            <span className="text-fg font-medium tabular whitespace-nowrap">
              {formatCount(s.value)} <span className="text-muted font-normal">· {pct(s.value)}</span>
            </span>
          </li>
        ))}
      </ul>
    </figure>
  );
}
