import React from 'react';
import { cx } from './cx';

const TONES = {
  neutral: 'bg-surface-2 text-muted border-line',
  primary: 'bg-primary-soft text-primary border-primary/20',
  accent: 'bg-accent-soft text-accent-fg border-accent/30 dark:text-accent',
  success: 'bg-success-soft text-success border-success/25',
  warning: 'bg-warning-soft text-warning border-warning/25',
  danger: 'bg-danger-soft text-danger border-danger/25',
  info: 'bg-info-soft text-info border-info/25',
  critical: 'bg-critical-soft text-critical border-critical/25',
};

/** Small status pill. `dot` adds a leading status dot. */
export default function Badge({ tone = 'neutral', dot = false, className = '', children, ...rest }) {
  return (
    <span
      className={cx(
        'inline-flex items-center gap-1.5 rounded-full border px-2 py-0.5 text-xs font-medium whitespace-nowrap',
        TONES[tone] || TONES.neutral,
        className
      )}
      {...rest}
    >
      {dot && <span className="h-1.5 w-1.5 rounded-full bg-current" aria-hidden="true" />}
      {children}
    </span>
  );
}

const LEVEL_TONES = { INFO: 'info', WARN: 'warning', ERROR: 'danger', CRITICAL: 'critical' };
const SEVERITY_TONES = { LOW: 'neutral', MEDIUM: 'warning', HIGH: 'danger', CRITICAL: 'critical' };
const STATUS_TONES = {
  ONLINE: 'success', DEGRADED: 'warning', OFFLINE: 'danger',
  SUCCESS: 'success', FAILED: 'danger', IN_PROGRESS: 'info', TIMED_OUT: 'warning', PENDING: 'info',
  ACTIVE: 'success', DISABLED: 'neutral',
};

/** Log level badge (INFO / WARN / ERROR / CRITICAL). */
export function LevelBadge({ level }) {
  const value = (level || 'INFO').toUpperCase();
  return <Badge tone={LEVEL_TONES[value] || 'neutral'}>{value}</Badge>;
}

/** Alert severity badge (LOW / MEDIUM / HIGH / CRITICAL). */
export function SeverityBadge({ severity }) {
  const value = (severity || 'LOW').toUpperCase();
  return <Badge tone={SEVERITY_TONES[value] || 'neutral'}>{value}</Badge>;
}

/** Server / transaction / account status badge with a dot. */
export function StatusBadge({ status, label }) {
  const value = (status || 'OFFLINE').toUpperCase();
  return (
    <Badge tone={STATUS_TONES[value] || 'neutral'} dot>
      {label || value.replace(/_/g, ' ')}
    </Badge>
  );
}

export const levelTone = (level) => LEVEL_TONES[(level || '').toUpperCase()] || 'neutral';
