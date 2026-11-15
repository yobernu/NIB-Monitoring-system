import { describe, it, expect, beforeEach, vi } from 'vitest';
import api, { logsApi } from './client';
import { classifyFailure, checkBackendHealth, connectivity, reportFailure, LIVENESS_URL } from './connectivity';

const httpError = (status, data = {}) => ({ message: `HTTP ${status}`, response: { status, data }, config: {} });
const networkError = () => Object.assign(new Error('Network Error'), { code: 'ERR_NETWORK', request: {} });

beforeEach(() => {
  connectivity.reset();
});

describe('classifyFailure — only real outages count', () => {
  it('network failures, 502, 504 and a proxy 503 are outages', () => {
    expect(classifyFailure(networkError())).toBe('network');
    expect(classifyFailure(httpError(502))).toBe('gateway');
    expect(classifyFailure(httpError(504))).toBe('gateway');
    expect(classifyFailure(httpError(503, '<html>Service Unavailable</html>'))).toBe('gateway');
    expect(classifyFailure({ code: 'ECONNABORTED', message: 'timeout', request: {} })).toBe('timeout');
  });

  it('business errors answered by the backend are not outages', () => {
    for (const status of [400, 401, 403, 404, 409, 422, 500]) {
      expect(classifyFailure(httpError(status, { code: 'X', message: 'm' }))).toBeNull();
    }
    expect(classifyFailure(httpError(503, { code: 'INGESTION_QUEUE_FULL', message: 'Queue full' }))).toBeNull();
    expect(classifyFailure({ code: 'ERR_CANCELED', name: 'CanceledError' })).toBeNull();
    expect(classifyFailure(new Error('programming error'))).toBeNull();
    expect(classifyFailure(null)).toBeNull();
  });
});

describe('checkBackendHealth — public liveness probe', () => {
  const fetchReturning = (ok, body) => vi.fn().mockResolvedValue({ ok, json: async () => body });

  it('is healthy only for {"status":"UP"} and calls the probe without credentials', async () => {
    const fetchImpl = fetchReturning(true, { status: 'UP' });
    expect(await checkBackendHealth(fetchImpl)).toBe(true);
    expect(fetchImpl).toHaveBeenCalledWith(LIVENESS_URL, expect.objectContaining({ credentials: 'omit', cache: 'no-store' }));
    const [, init] = fetchImpl.mock.calls[0];
    expect(init.headers).not.toHaveProperty('Authorization');
  });

  it('DOWN, HTTP errors, bad JSON and network failures are unhealthy', async () => {
    expect(await checkBackendHealth(fetchReturning(true, { status: 'DOWN' }))).toBe(false);
    expect(await checkBackendHealth(fetchReturning(false, { status: 'UP' }))).toBe(false);
    expect(await checkBackendHealth(vi.fn().mockResolvedValue({ ok: true, json: async () => { throw new Error('html'); } }))).toBe(false);
    expect(await checkBackendHealth(vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))).toBe(false);
    expect(await checkBackendHealth(undefined)).toBe(false);
  });
});

describe('API client wiring', () => {
  let next;
  beforeEach(() => {
    api.defaults.adapter = async (config) => {
      if (next === 'network') throw networkError();
      const res = { data: next.data ?? {}, status: next.status, statusText: '', headers: {}, config };
      if (next.status >= 400) {
        const err = new Error('Request failed with status code ' + next.status);
        err.response = res;
        err.config = config;
        throw err;
      }
      return res;
    };
  });

  it('a network failure marks the backend unreachable; the next answer marks it reachable again', async () => {
    next = 'network';
    await expect(logsApi.getStats()).rejects.toBeTruthy();
    expect(connectivity.isReachable()).toBe(false);

    next = { status: 200, data: {} };
    await logsApi.getStats();
    expect(connectivity.isReachable()).toBe(true);
  });

  it('403 / 422 / business 503 never mark the backend unreachable', async () => {
    for (const r of [
      { status: 403, data: { code: 'FORBIDDEN', message: 'no' } },
      { status: 422, data: { code: 'SEARCH_TOO_BROAD', message: 'narrow it' } },
      { status: 503, data: { code: 'INGESTION_QUEUE_FULL', message: 'full' } },
    ]) {
      next = r;
      await expect(logsApi.getLogs({})).rejects.toBeTruthy();
      expect(connectivity.isReachable()).toBe(true);
    }
  });

  it('a 502 from the proxy marks the backend unreachable', async () => {
    next = { status: 502, data: '<html>Bad Gateway</html>' };
    await expect(logsApi.getStats()).rejects.toBeTruthy();
    expect(connectivity.isReachable()).toBe(false);
  });

  it('a single timeout is confirmed against the liveness probe before raising the banner', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue({ ok: true, json: async () => ({ status: 'UP' }) });
    reportFailure({ code: 'ECONNABORTED', request: {} });
    await vi.waitFor(() => expect(fetchSpy).toHaveBeenCalled());
    expect(connectivity.isReachable()).toBe(true);

    fetchSpy.mockResolvedValue({ ok: false, json: async () => ({}) });
    reportFailure({ code: 'ECONNABORTED', request: {} });
    await vi.waitFor(() => expect(connectivity.isReachable()).toBe(false));
    fetchSpy.mockRestore();
  });
});
