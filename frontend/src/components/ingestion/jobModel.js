/** Ingestion job lifecycle (GET /api/ingestion/jobs). */
export const JOB_STATUS = Object.freeze({
  QUEUED: 'QUEUED',
  RUNNING: 'RUNNING',
  COMPLETED: 'COMPLETED',
  FAILED: 'FAILED',
});

export const JOB_STATUS_LABELS = {
  QUEUED: 'Queued',
  RUNNING: 'Running',
  COMPLETED: 'Completed',
  FAILED: 'Failed',
};

export const JOB_STATUS_TONES = {
  QUEUED: 'neutral',
  RUNNING: 'info',
  COMPLETED: 'success',
  FAILED: 'danger',
};

export const JOB_SOURCE_LABELS = { UPLOAD: 'Upload', WATCHER: 'Watcher' };

const normalise = (status) => String(status || '').toUpperCase();

export const isActiveJob = (job) => {
  const s = normalise(job?.status);
  return s === JOB_STATUS.QUEUED || s === JOB_STATUS.RUNNING;
};

export const isTerminalJob = (job) => {
  const s = normalise(job?.status);
  return s === JOB_STATUS.COMPLETED || s === JOB_STATUS.FAILED;
};

const toNumber = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
};

/** 0–100; completed jobs are always 100 %. */
export function jobPercent(job) {
  if (normalise(job?.status) === JOB_STATUS.COMPLETED) return 100;
  return Math.min(100, Math.max(0, Math.round(toNumber(job?.progressPercent))));
}

export const formatCount = (v) => toNumber(v).toLocaleString();

export function formatBytes(bytes) {
  const n = toNumber(bytes);
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / (1024 * 1024)).toFixed(1)} MB`;
}

/** "850 ms", "12 s", "3 min 05 s". */
export function formatDuration(ms) {
  if (ms === null || ms === undefined || ms === '') return null;
  const n = Number(ms);
  if (!Number.isFinite(n) || n < 0) return null;
  if (n < 1000) return `${Math.round(n)} ms`;
  const seconds = Math.round(n / 1000);
  if (seconds < 60) return `${seconds} s`;
  const minutes = Math.floor(seconds / 60);
  return `${minutes} min ${String(seconds % 60).padStart(2, '0')} s`;
}
