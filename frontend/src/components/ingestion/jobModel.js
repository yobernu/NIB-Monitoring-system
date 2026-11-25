/** Ingestion job lifecycle (GET /api/ingestion/jobs). */
export const JOB_STATUS = Object.freeze({
  CLAIMING: 'CLAIMING',
  QUEUED: 'QUEUED',
  RUNNING: 'RUNNING',
  RETRYING: 'RETRYING',
  COMPLETED: 'COMPLETED',
  FAILED: 'FAILED',
  REJECTED: 'REJECTED',
  DUPLICATE: 'DUPLICATE',
});

export const JOB_STATUS_LABELS = {
  CLAIMING: 'Claiming',
  QUEUED: 'Queued',
  RUNNING: 'Running',
  RETRYING: 'Waiting to retry',
  COMPLETED: 'Completed',
  FAILED: 'Failed',
  REJECTED: 'Rejected',
  DUPLICATE: 'Duplicate',
};

export const JOB_STATUS_TONES = {
  CLAIMING: 'neutral',
  QUEUED: 'neutral',
  RUNNING: 'info',
  RETRYING: 'warning',
  COMPLETED: 'success',
  FAILED: 'danger',
  REJECTED: 'warning',
  DUPLICATE: 'neutral',
};

/** Operator-readable meaning of the backend's reason codes (unknown codes are shown as they are). */
export const JOB_REASON_LABELS = {
  UNKNOWN_NODE: 'No node could be determined for the file',
  AMBIGUOUS_NODE: 'Several nodes match the file name',
  FORMAT_MISMATCH: "Not in the node's log format",
  UNSUPPORTED_FORMAT: 'The node has no supported log format',
  NODE_NOT_REGISTERED: 'The node is no longer registered',
  DUPLICATE_CONTENT: 'Same content was already ingested',
  LINK_NOT_ALLOWED: 'Symbolic link (refused)',
  HARD_LINK_NOT_ALLOWED: 'Hard link (refused)',
  NOT_A_REGULAR_FILE: 'Not a regular file',
  FILE_TOO_LARGE: 'File larger than the limit',
  EMPTY_FILE: 'Empty file',
  BINARY_FILE: 'Binary content, not log text',
  CORRUPT_GZIP: 'Corrupt or truncated .gz file',
  GZIP_LIMIT: 'Compressed file exceeds the safety limits',
  ARCHIVE_NOT_SUPPORTED: 'Archives (.zip, .7z, .tar) are not ingested',
  UNSUPPORTED_FILE_TYPE: 'Not a .log, .txt or .csv file',
  DATABASE_UNAVAILABLE: 'Database unavailable',
  SOURCE_MISSING: 'The file disappeared',
  FILE_UNREADABLE: 'The file could not be read',
  INGESTION_ERROR: 'Ingestion error',
  INTERNAL_ERROR: 'Unexpected error',
};

export const reasonLabel = (code) => (code ? JOB_REASON_LABELS[code] || code : null);

/** Status presets of the jobs page filter (comma-separated status lists understood by the API). */
export const JOB_STATUS_FILTERS = [
  { value: '', label: 'All statuses' },
  { value: 'CLAIMING,QUEUED,RUNNING,RETRYING', label: 'In progress' },
  { value: 'FAILED,REJECTED', label: 'Needs attention' },
  { value: 'COMPLETED', label: 'Completed' },
  { value: 'FAILED', label: 'Failed' },
  { value: 'REJECTED', label: 'Rejected' },
  { value: 'DUPLICATE', label: 'Duplicate' },
];

export const JOB_SOURCE_LABELS = { UPLOAD: 'Upload', WATCHER: 'Watcher' };

const normalise = (status) => String(status || '').toUpperCase();

const ACTIVE = new Set([JOB_STATUS.CLAIMING, JOB_STATUS.QUEUED, JOB_STATUS.RUNNING, JOB_STATUS.RETRYING]);
const TERMINAL = new Set([JOB_STATUS.COMPLETED, JOB_STATUS.FAILED, JOB_STATUS.REJECTED, JOB_STATUS.DUPLICATE]);

export const isActiveJob = (job) => ACTIVE.has(normalise(job?.status));

export const isTerminalJob = (job) => TERMINAL.has(normalise(job?.status));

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
  if (n < 1024 * 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`;
  return `${(n / (1024 * 1024 * 1024)).toFixed(1)} GB`;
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
