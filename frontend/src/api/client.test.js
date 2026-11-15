import { describe, it, expect, beforeEach, vi } from 'vitest';
import api, {
  authApi, logsApi, alertsApi, usersApi, transactionsApi, serversApi, ingestionApi, getErrorMessage, getErrorCode,
  SESSION_EXPIRED_EVENT, PASSWORD_CHANGE_REQUIRED_EVENT,
} from './client';

/**
 * Intercepts every outgoing request at the axios adapter level so we can
 * assert on the final URL, headers, params and body without a server.
 */
let sent;
let nextResponse;
beforeEach(() => {
  sent = [];
  nextResponse = { status: 200, data: {} };
  api.defaults.adapter = async (config) => {
    sent.push(config);
    const res = { data: nextResponse.data, status: nextResponse.status, statusText: '', headers: {}, config };
    if (nextResponse.status >= 400) {
      const err = new Error('Request failed with status code ' + nextResponse.status);
      err.response = res;
      err.config = config;
      throw err;
    }
    return res;
  };
});

const header = (cfg, name) => cfg.headers?.get?.(name) ?? cfg.headers?.[name];

describe('api client — auth header (NFR-1.2)', () => {
  it('attaches the stored JWT as a Bearer token', async () => {
    localStorage.setItem('nib_token', 'abc.def.ghi');
    await logsApi.getStats();
    expect(header(sent[0], 'Authorization')).toBe('Bearer abc.def.ghi');
  });

  it('sends no Authorization header when logged out', async () => {
    await authApi.login('emeliya', 'pw');
    expect(header(sent[0], 'Authorization')).toBeFalsy();
  });

  it('login posts credentials to /auth/login', async () => {
    await authApi.login('emeliya', 'NibOperator2026!');
    expect(sent[0].method).toBe('post');
    expect(sent[0].url).toBe('/auth/login');
    expect(JSON.parse(sent[0].data)).toEqual({ username: 'emeliya', password: 'NibOperator2026!' });
  });

  it('security: an expired/invalid session (401) clears the stored token', async () => {
    localStorage.setItem('nib_token', 'expired');
    localStorage.setItem('nib_user', '{"username":"taye"}');
    nextResponse = { status: 401, data: {} };
    await logsApi.getStats().catch(() => {});
    expect(localStorage.getItem('nib_token')).toBeNull();
  });

  it('401 on a data request clears the profile and announces session expiry', async () => {
    localStorage.setItem('nib_token', 'expired');
    localStorage.setItem('nib_user', '{"username":"taye"}');
    const listener = vi.fn();
    window.addEventListener(SESSION_EXPIRED_EVENT, listener);
    nextResponse = { status: 401, data: { code: 'UNAUTHENTICATED' } };
    await expect(transactionsApi.getStats()).rejects.toBeTruthy();
    window.removeEventListener(SESSION_EXPIRED_EVENT, listener);
    expect(listener).toHaveBeenCalledTimes(1);
    expect(localStorage.getItem('nib_user')).toBeNull();
  });

  it('401 from /auth/login (bad credentials) does NOT end the session or fire the event', async () => {
    localStorage.setItem('nib_token', 'still-valid');
    const listener = vi.fn();
    window.addEventListener(SESSION_EXPIRED_EVENT, listener);
    nextResponse = { status: 401, data: { message: 'Invalid username or password' } };
    await authApi.login('x', 'y').catch(() => {});
    window.removeEventListener(SESSION_EXPIRED_EVENT, listener);
    expect(listener).not.toHaveBeenCalled();
    expect(localStorage.getItem('nib_token')).toBe('still-valid');
  });

  it('403 PASSWORD_CHANGE_REQUIRED fires the password-change event; a plain 403 does not', async () => {
    const listener = vi.fn();
    window.addEventListener(PASSWORD_CHANGE_REQUIRED_EVENT, listener);
    nextResponse = { status: 403, data: { code: 'FORBIDDEN' } };
    await logsApi.getStats().catch(() => {});
    expect(listener).not.toHaveBeenCalled();
    nextResponse = { status: 403, data: { code: 'PASSWORD_CHANGE_REQUIRED' } };
    await logsApi.getStats().catch(() => {});
    window.removeEventListener(PASSWORD_CHANGE_REQUIRED_EVENT, listener);
    expect(listener).toHaveBeenCalledTimes(1);
  });

  it('logout sends the token explicitly (storage is cleared right after)', async () => {
    await authApi.logout('tok-123');
    expect(sent[0].url).toBe('/auth/logout');
    expect(header(sent[0], 'Authorization')).toBe('Bearer tok-123');
  });

  it('changePassword sends current + new password with PUT', async () => {
    await authApi.changePassword('Old#Passw0rd!!', 'New#Passw0rd!!');
    expect(sent[0].method).toBe('put');
    expect(sent[0].url).toBe('/auth/password');
    expect(JSON.parse(sent[0].data)).toEqual({ currentPassword: 'Old#Passw0rd!!', newPassword: 'New#Passw0rd!!' });
  });

  it('every request has a timeout so a hung backend cannot freeze the console', async () => {
    await logsApi.getStats();
    expect(sent[0].timeout).toBeGreaterThan(0);
  });
});

describe('getErrorMessage', () => {
  it('prefers the backend message, then error, then fallback', () => {
    expect(getErrorMessage({ response: { data: { message: 'M', error: 'E' } } })).toBe('M');
    expect(getErrorMessage({ response: { data: { error: 'E' } } })).toBe('E');
    expect(getErrorMessage({ response: { data: {} } }, 'F')).toBe('F');
  });

  it('reports network failures without leaking internals', () => {
    expect(getErrorMessage(new Error('connect ECONNREFUSED 10.10.10.21:8080'))).toMatch(/unable to reach the server/i);
  });
});

describe('api client — log viewer & upload', () => {
  it('passes log filters as query params', async () => {
    await logsApi.getLogs({ page: 2, size: 20, isOnline: true, businessOnly: true, serverName: 'nib-wso2-esb01' });
    expect(sent[0].url).toBe('/logs');
    expect(sent[0].params).toEqual({ page: 2, size: 20, isOnline: true, businessOnly: true, serverName: 'nib-wso2-esb01' });
  });

  it('uploads multipart with file + serverName and lets the browser set the boundary', async () => {
    localStorage.setItem('nib_token', 't');
    const file = new File(['line'], 'superapp.log', { type: 'text/plain' });
    await logsApi.uploadLogFile(file, 'nib-superapp-srv01');
    const cfg = sent[0];
    expect(cfg.url).toBe('/logs/upload');
    expect(cfg.data).toBeInstanceOf(FormData);
    expect(cfg.data.get('file').name).toBe('superapp.log');
    expect(cfg.data.get('serverName')).toBe('nib-superapp-srv01');
    const ct = header(cfg, 'Content-Type');
    expect(ct === undefined || ct === null || !String(ct).includes('application/json')).toBe(true);
  });
});

describe('api client — transactions', () => {
  it('ledger params and drill-down URLs', async () => {
    await transactionsApi.getTransactions({ page: 0, size: 15, status: 'FAILED' });
    await transactionsApi.getTrace('TX-NIB-10001');
    await transactionsApi.getCorrelatedLogs('TX-NIB-10001');
    expect(sent[0].params).toEqual({ page: 0, size: 15, status: 'FAILED' });
    expect(sent[1].url).toBe('/transactions/TX-NIB-10001');
    expect(sent[2].url).toBe('/transactions/TX-NIB-10001/logs');
  });

  it('security: transaction ids are URL-encoded (no path injection)', async () => {
    await transactionsApi.getTrace('../users/1');
    expect(sent[0].url).not.toContain('../');
  });

  it('security: every path parameter is encoded', async () => {
    await serversApi.updateStatus('a/b?c', 'ONLINE');
    await logsApi.unmask('1/../2', 'Dispute ticket #123');
    await usersApi.resetPassword('7#x', 'x');
    expect(sent[0].url).toBe('/servers/a%2Fb%3Fc/status');
    expect(sent[1].url).toBe('/logs/1%2F..%2F2/unmask');
    expect(sent[2].url).toBe('/users/7%23x/password');
  });
});

describe('api client — alerts (FR-6.2 server-side paging & filters)', () => {
  it('forwards paging and filter params to GET /alerts', async () => {
    await alertsApi.getAlerts({ page: 3, size: 15, severity: 'CRITICAL', acknowledged: false });
    expect(sent[0].url).toBe('/alerts');
    expect(sent[0].params).toEqual({ page: 3, size: 15, severity: 'CRITICAL', acknowledged: false });
  });

  it('acknowledge posts to the alert id', async () => {
    await alertsApi.acknowledge(42);
    expect(sent[0].method).toBe('post');
    expect(sent[0].url).toBe('/alerts/42/acknowledge');
  });
});

describe('api client — users', () => {
  it('toggleStatus sends explicit enabled flag', async () => {
    await usersApi.toggleStatus(7, false);
    expect(sent[0].method).toBe('put');
    expect(sent[0].url).toBe('/users/7/status');
    expect(JSON.parse(sent[0].data)).toEqual({ enabled: false });
  });

  it('toggleStatus without flag sends empty body (server toggles)', async () => {
    await usersApi.toggleStatus(7);
    expect(JSON.parse(sent[0].data)).toEqual({});
  });

  it('admin password reset uses PUT /users/{id}/password', async () => {
    await usersApi.resetPassword(5, 'Temp#Passw0rd!!');
    expect(sent[0].method).toBe('put');
    expect(sent[0].url).toBe('/users/5/password');
    expect(JSON.parse(sent[0].data)).toEqual({ newPassword: 'Temp#Passw0rd!!' });
  });

  it('updateRoles and createUser payloads', async () => {
    await usersApi.updateRoles(3, ['ROLE_AUDITOR']);
    await usersApi.createUser({ username: 'abebe', password: 'x', fullName: 'Abebe', email: 'a@nibbank.et', roles: ['ROLE_OPERATOR'] });
    expect(JSON.parse(sent[0].data)).toEqual({ roles: ['ROLE_AUDITOR'] });
    expect(sent[1].url).toBe('/users');
    expect(JSON.parse(sent[1].data).username).toBe('abebe');
  });
});

describe('api client — ingestion jobs & search strategy (Phase 3)', () => {
  it('uploads return the 202 job reference unchanged', async () => {
    nextResponse = { status: 202, data: { jobId: 5, status: 'QUEUED', serverName: 'nib-t24-core01', fileName: 'a.log' } };
    const res = await logsApi.uploadLogFile(new File(['x'], 'a.log'), 'nib-t24-core01');
    expect(res.status).toBe(202);
    expect(res.data.jobId).toBe(5);
  });

  it('omits serverName when none is chosen (server detected from the file name)', async () => {
    await logsApi.uploadLogFile(new File(['x'], 'wso2.log'), '');
    expect(sent[0].data.has('serverName')).toBe(false);
  });

  it('job status and job list endpoints', async () => {
    await ingestionApi.getJob(12);
    await ingestionApi.listJobs({ page: 0, size: 10, status: 'RUNNING' });
    expect(sent[0].url).toBe('/ingestion/jobs/12');
    expect(sent[1].url).toBe('/ingestion/jobs');
    expect(sent[1].params).toEqual({ page: 0, size: 10, status: 'RUNNING' });
  });

  it('security: job ids are URL-encoded', async () => {
    await ingestionApi.getJob('1/../../users');
    expect(sent[0].url).toBe('/ingestion/jobs/1%2F..%2F..%2Fusers');
  });

  it('searchIn is forwarded to the list and the export', async () => {
    await logsApi.getLogs({ page: 0, size: 20, search: 'TX-1', searchIn: 'TRANSACTION' });
    await logsApi.exportCsv({ search: 'TX-1', searchIn: 'TRANSACTION' });
    expect(sent[0].params).toMatchObject({ searchIn: 'TRANSACTION' });
    expect(sent[1].url).toBe('/logs/export');
    expect(sent[1].params).toEqual({ search: 'TX-1', searchIn: 'TRANSACTION' });
  });

  it('getErrorCode reads the standard error body', async () => {
    nextResponse = { status: 409, data: { status: 409, code: 'DUPLICATE_FILE', error: 'Conflict', message: 'dup' } };
    const err = await logsApi.uploadLogFile(new File(['x'], 'a.log'), 'n').catch((e) => e);
    expect(getErrorCode(err)).toBe('DUPLICATE_FILE');
    expect(getErrorCode(new Error('network'))).toBeNull();
    expect(getErrorCode({ response: { data: { code: 42 } } })).toBeNull();
  });
});
