import axios from 'axios';
import { getToken, clearSession } from '../auth/session';
import { connectivity, reportFailure } from './connectivity';

/** Window events used to notify the app shell about authentication state changes. */
export const SESSION_EXPIRED_EVENT = 'nib:session-expired';
export const PASSWORD_CHANGE_REQUIRED_EVENT = 'nib:password-change-required';

const DEFAULT_TIMEOUT_MS = 30_000;
const UPLOAD_TIMEOUT_MS = 5 * 60_000;

const api = axios.create({
  baseURL: '/api',
  timeout: DEFAULT_TIMEOUT_MS,
  headers: {
    'Content-Type': 'application/json',
  },
});

/** Encodes a single path segment so ids can never alter the request path (e.g. "../users"). */
const seg = (value) => encodeURIComponent(String(value));

api.interceptors.request.use((config) => {
  const token = getToken();
  if (token && !config.headers.Authorization) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  // Let the browser set the multipart boundary for FormData bodies
  if (config.data instanceof FormData) {
    delete config.headers['Content-Type'];
  }
  return config;
});

// Endpoints whose 401 means "bad credentials" (or a logout race) rather than an expired session
const AUTH_ENDPOINTS_WITHOUT_SESSION = ['/auth/login', '/auth/logout'];

api.interceptors.response.use(
  (response) => {
    connectivity.markReachable();
    return response;
  },
  (error) => {
    // Network failure / 502 / 504 / proxy 503 → the shell shows the "backend unreachable" banner
    if (!reportFailure(error) && error?.response) connectivity.markReachable();
    const status = error?.response?.status;
    const url = error?.config?.url || '';
    const isCredentialEndpoint = AUTH_ENDPOINTS_WITHOUT_SESSION.some((p) => url.startsWith(p));

    if (status === 401 && !isCredentialEndpoint) {
      clearSession();
      window.dispatchEvent(new CustomEvent(SESSION_EXPIRED_EVENT));
    } else if (status === 403 && error?.response?.data?.code === 'PASSWORD_CHANGE_REQUIRED') {
      window.dispatchEvent(new CustomEvent(PASSWORD_CHANGE_REQUIRED_EVENT));
    }
    return Promise.reject(error);
  }
);

/**
 * Extracts a human-readable message from an API error using the backend's
 * standard error body `{ code, error, message }`.
 */
/** Message for an over-broad Logs search the database refused to run (422 SEARCH_TOO_BROAD). */
export const SEARCH_TOO_BROAD_MESSAGE =
  'This search matches too many log lines to run quickly. Narrow it with a node, level, mode or more specific words.';

export function getErrorMessage(error, fallback = 'Unexpected error. Please try again.') {
  const data = error?.response?.data;
  if (data && typeof data === 'object') {
    if (typeof data.message === 'string' && data.message.trim()) return data.message;
    if (typeof data.error === 'string' && data.error.trim()) return data.error;
  }
  if (!error?.response && error?.message) {
    return 'Unable to reach the server. Check your connection and try again.';
  }
  return fallback;
}

export const authApi = {
  login: (username, password) => api.post('/auth/login', { username, password }),
  getMe: () => api.get('/auth/me'),
  changePassword: (currentPassword, newPassword) => api.put('/auth/password', { currentPassword, newPassword }),
  /** Revokes all tokens of the user. The token is passed explicitly because storage is cleared right after. */
  logout: (token) => api.post('/auth/logout', null, token ? { headers: { Authorization: `Bearer ${token}` } } : undefined),
};

export const logsApi = {
  /**
   * Paged log query. Besides the filters, `search` + `searchIn` ('AUTO' | 'TEXT' | 'TRANSACTION' | 'CUSTOMER')
   * select the search strategy. The response may flag `totalCapped: true` (totalItems is then a lower bound).
   */
  getLogs: (params) => api.get('/logs', { params }),
  getStats: () => api.get('/logs/stats'),
  /** Channel codes worth offering in the filter: those configured on nodes plus those read from entries. */
  getChannels: () => api.get('/logs/channels'),
  /** Bucketed log volume by level. range: '24h' | '7d' | '30d' */
  getTimeseries: (range = '24h') => api.get('/logs/stats/timeseries', { params: { range } }),
  unmask: (id, justification) => api.post(`/logs/${seg(id)}/unmask`, { justification }),
  simulateLiveLog: () => api.post('/logs/simulate'),
  /** Server-side masked CSV export (LOGS_EXPORT). Same filter params as getLogs (incl. searchIn); resolves to a Blob. */
  exportCsv: (params) => api.get('/logs/export', { params, responseType: 'blob', timeout: UPLOAD_TIMEOUT_MS }),
  /**
   * Asynchronous ingestion (SERVERS_MANAGE). The server stores the file and answers 202
   * `{ jobId, status: 'QUEUED', serverName, fileName, message }`; progress is read with ingestionApi.getJob.
   * 409 DUPLICATE_FILE: the same file was already ingested / is in progress for that node.
   * 503 INGESTION_QUEUE_FULL: retry later.
   */
  uploadLogFile: (file, serverName) => {
    const formData = new FormData();
    formData.append('file', file);
    if (serverName) formData.append('serverName', serverName);
    return api.post('/logs/upload', formData, { timeout: UPLOAD_TIMEOUT_MS });
  },
};

/** Ingestion jobs (uploads and directory-watcher files), SERVERS_MANAGE. */
export const ingestionApi = {
  /** JobDTO: { id, source, fileName, serverName, status, progressPercent, linesRead, ingestedCount, skippedCount, errorMessage, ... } */
  getJob: (id) => api.get(`/ingestion/jobs/${seg(id)}`),
  /**
   * params: { page, size, status ('FAILED,REJECTED'…), source ('UPLOAD' | 'WATCHER'), serverName ('_unrouted' = no node),
   * from, to ('YYYY-MM-DD'), q (part of the file name) } → { jobs, currentPage, totalItems, totalPages } (newest first)
   */
  listJobs: (params) => api.get('/ingestion/jobs', { params }),
  /**
   * Retries a failed or fixable rejected folder delivery as a new job (202 → JobDTO). `serverName` only for files that
   * could not be attributed (job.nodeChoiceRequired). 409 codes: JOB_NOT_RETRYABLE, JOB_SUPERSEDED, RE_UPLOAD_REQUIRED, FILE_GONE.
   */
  retryJob: (id, serverName) => api.post(`/ingestion/jobs/${seg(id)}/retry`, null, { params: serverName ? { serverName } : {} }),
  /** Watcher scans, disks, files waiting per node, pending / 24 h outcomes, silent nodes, workers. */
  getStatus: () => api.get('/ingestion/status'),
};

/** Error code of a standard API error body, if any. */
export function getErrorCode(error) {
  const code = error?.response?.data?.code;
  return typeof code === 'string' ? code : null;
}

export const serversApi = {
  getServers: () => api.get('/servers'),
  getServer: (name) => api.get(`/servers/${seg(name)}`),
  updateStatus: (name, status) => api.post(`/servers/${seg(name)}/status`, { status }),
  /** ROLE_ADMIN: register / edit / remove a monitored node. */
  createServer: (data) => api.post('/servers', data),
  updateServer: (name, data) => api.put(`/servers/${seg(name)}`, data),
  deleteServer: (name) => api.delete(`/servers/${seg(name)}`),
  /** SERVERS_MANAGE: push CPU / memory / disk utilisation (0-100). */
  updateMetrics: (name, metrics) => api.put(`/servers/${seg(name)}/metrics`, metrics),
};

export const transactionsApi = {
  getTransactions: (params) => api.get('/transactions', { params }),
  getTrace: (txId) => api.get(`/transactions/${seg(txId)}`),
  getCorrelatedLogs: (txId) => api.get(`/transactions/${seg(txId)}/logs`),
  getStats: () => api.get('/transactions/stats'),
  /** Bucketed transaction outcomes and latency. range: '24h' | '7d' | '30d' */
  getTimeseries: (range = '24h') => api.get('/transactions/stats/timeseries', { params: { range } }),
};

export const alertsApi = {
  getAlerts: (params) => api.get('/alerts', { params }),
  acknowledge: (id) => api.post(`/alerts/${seg(id)}/acknowledge`),
  dispatchEmail: (id) => api.post(`/alerts/${seg(id)}/dispatch-email`),
};

export const usersApi = {
  getUsers: () => api.get('/users'),
  getUser: (id) => api.get(`/users/${seg(id)}`),
  createUser: (userData) => api.post('/users', userData),
  toggleStatus: (id, enabled) => api.put(`/users/${seg(id)}/status`, enabled !== undefined ? { enabled } : {}),
  updateRoles: (id, roles) => api.put(`/users/${seg(id)}/roles`, { roles }),
  resetPassword: (id, newPassword) => api.put(`/users/${seg(id)}/password`, { newPassword }),
  /** Edit profile fields: { fullName, email, department } */
  updateUser: (id, data) => api.put(`/users/${seg(id)}`, data),
  /** Soft delete (deactivates and hides the account; the username is never reused). */
  deleteUser: (id) => api.delete(`/users/${seg(id)}`),
  /** Clears the sign-in lockout on one account, leaving its password alone. */
  unlockUser: (id) => api.post(`/users/${seg(id)}/unlock`),
  /** Clears every sign-in lockout, for accounts and for client addresses. */
  clearLockouts: () => api.post('/users/lockouts/clear'),
};

export const rolesApi = {
  getRoles: () => api.get('/roles'),
  getPermissions: () => api.get('/roles/permissions'),
  createRole: (roleData) => api.post('/roles', roleData),
  /** { description?, permissions: [names] } */
  updateRole: (id, data) => api.put(`/roles/${seg(id)}`, data),
  deleteRole: (id) => api.delete(`/roles/${seg(id)}`),
};

export const incidentsApi = {
  getIncidents: (params) => api.get('/incidents', { params }),
  getIncident: (id) => api.get(`/incidents/${seg(id)}`),
  getSummary: () => api.get('/incidents/summary'),
  createIncident: (data) => api.post('/incidents', data),
  updateStatus: (id, status) => api.put(`/incidents/${seg(id)}/status`, { status }),
  assignIncident: (id, assignedTo) => api.put(`/incidents/${seg(id)}/assign`, { assignedTo }),
  appendNote: (id, note) => api.post(`/incidents/${seg(id)}/notes`, { note }),
  /** Users who may own incidents: [{ username, fullName }] */
  getAssignees: () => api.get('/incidents/assignees'),
};

/** ROLE_ADMIN: data-retention policy and purge (the PII audit ledger, incidents and users are never purged). */
export const adminApi = {
  /** { enabled, logsDays, tracesDays, alertsDays, archiveDays, schedule, neverPurged, archivesNeverPurged, lastRun } */
  getRetention: () => api.get('/admin/retention'),
  /** Runs a purge now → { startedAt, finishedAt, triggeredBy, logsDeleted, tracesDeleted, hopsDeleted, alertsDeleted, jobsDeleted, filesDeleted } */
  runRetention: () => api.post('/admin/retention/run', null, { timeout: UPLOAD_TIMEOUT_MS }),
};

/**
 * ROLE_ADMIN: the run-time configuration of the monitor (table app_settings), grouped for the settings page.
 * Response: { total, groups: [{ id, label, description, settings: [{ key, label, description, type, value,
 * defaultValue, min, max, unit, updatedAt, updatedBy }] }] }. `type` is BOOLEAN | INTEGER | LONG | TEXT | EMAIL |
 * EMAIL_LIST | CRON. A change takes effect without a restart; 400 names the setting that was refused.
 */
export const settingsApi = {
  getSettings: () => api.get('/admin/settings'),
  /** values: { [key]: stringValue } — validated as one change, so nothing is stored when one value is refused. */
  updateSettings: (values) => api.put('/admin/settings', { values }),
  /** Restores every parameter to the value it shipped with. */
  resetSettings: () => api.post('/admin/settings/reset'),
  /**
   * keys: the complete set of parameters to keep off this administrator's own settings page — not a delta, so
   * sending what the page is showing is always right. An empty list shows every parameter again. Nobody else's
   * page changes and no value changes: a hidden parameter goes on being used exactly as before.
   */
  updateHidden: (keys) => api.put('/admin/settings/hidden', { keys }),
};

export const auditApi = {
  /** PII access ledger. params: { operator, recordId, from: 'YYYY-MM-DD', to: 'YYYY-MM-DD', page, size } */
  getPiiAudit: (params) => api.get('/audit/pii', { params }),
};

export const chatApi = {
  query: (query) => api.post('/chat', { query }),
};

export default api;
