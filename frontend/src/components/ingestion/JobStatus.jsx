import React from 'react';
import { Badge, cx } from '../ui';
import { JOB_STATUS_LABELS, JOB_STATUS_TONES, isActiveJob, jobPercent } from './jobModel';

export function JobStatusBadge({ status }) {
  const value = String(status || 'QUEUED').toUpperCase();
  return (
    <Badge tone={JOB_STATUS_TONES[value] || 'neutral'} dot>
      {JOB_STATUS_LABELS[value] || value}
    </Badge>
  );
}

const BAR_TONES = { COMPLETED: 'bg-success', FAILED: 'bg-danger' };

/** Accessible progress bar for one ingestion job. */
export function JobProgressBar({ job, label, className = '' }) {
  const status = String(job?.status || '').toUpperCase();
  const percent = jobPercent(job);
  return (
    <div
      role="progressbar"
      aria-label={label || `Progress of ${job?.fileName || 'ingestion job'}`}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={percent}
      aria-valuetext={`${percent}% (${(JOB_STATUS_LABELS[status] || status || 'queued').toLowerCase()})`}
      className={cx('h-2 w-full rounded-full bg-surface-2 overflow-hidden', className)}
    >
      <div
        className={cx(
          'h-full rounded-full transition-[width] duration-500',
          BAR_TONES[status] || 'bg-primary',
          isActiveJob(job) && percent === 0 && 'animate-pulse'
        )}
        style={{ width: `${isActiveJob(job) && percent === 0 ? 4 : percent}%` }}
      />
    </div>
  );
}
