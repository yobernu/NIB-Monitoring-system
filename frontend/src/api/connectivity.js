/**
 * Backend reachability, shared by the API client, pollers and the "backend unreachable" banner.
 *
 * Only real outages count: no HTTP response at all, or 502/504 (and a 503 without the backend's own
 * error body, i.e. from the reverse proxy). Business errors — 4xx, or a 503 such as
 * INGESTION_QUEUE_FULL that carries an API error `code` — never mark the backend unreachable.
 * While unreachable, pollers pause and the banner checks the public liveness probe every 10 s.
 */
export const LIVENESS_URL = '/actuator/health/liveness';
export const HEALTH_CHECK_INTERVAL_MS = 10_000;

const INITIAL = Object.freeze({ reachable: true, since: null });
let state = INITIAL;
const listeners = new Set();

function setState(next) {
  state = next;
  listeners.forEach((listener) => listener());
}

export const connectivity = {
  getSnapshot: () => state,
  subscribe(listener) {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },
  isReachable: () => state.reachable,
  markUnreachable() {
    if (state.reachable) setState({ reachable: false, since: Date.now() });
  },
  markReachable() {
    if (!state.reachable) setState({ reachable: true, since: null });
  },
  /** Test helper: back to the initial (reachable) state. */
  reset() {
    setState(INITIAL);
  },
};

/**
 * Classifies a failed axios request: 'network' | 'timeout' | 'gateway' for outages, null for anything the
 * backend answered itself (including all 4xx and business 503s).
 */
export function classifyFailure(error) {
  if (!error || error.code === 'ERR_CANCELED' || error.name === 'CanceledError') return null;
  const response = error.response;
  if (!response) {
    if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') return 'timeout';
    if (error.code === 'ERR_NETWORK' || error.request) return 'network';
    return null;
  }
  const { status, data } = response;
  if (status === 502 || status === 504) return 'gateway';
  const hasApiErrorBody = data && typeof data === 'object' && typeof data.code === 'string';
  if (status === 503 && !hasApiErrorBody) return 'gateway';
  return null;
}

/** Calls the public liveness probe without credentials. Resolves true only for {"status":"UP"}. */
export async function checkBackendHealth(fetchImpl = globalThis.fetch) {
  if (typeof fetchImpl !== 'function') return false;
  try {
    const res = await fetchImpl(LIVENESS_URL, {
      method: 'GET',
      cache: 'no-store',
      credentials: 'omit',
      headers: { Accept: 'application/json' },
    });
    if (!res?.ok) return false;
    const body = await res.json().catch(() => null);
    return body?.status === 'UP';
  } catch {
    return false;
  }
}

/** Records the outcome of an API call. A single timeout is confirmed against the probe first (slow query ≠ outage). */
export function reportFailure(error) {
  const kind = classifyFailure(error);
  if (!kind) return null;
  if (kind === 'timeout') {
    checkBackendHealth().then((up) => {
      if (!up) connectivity.markUnreachable();
    });
  } else {
    connectivity.markUnreachable();
  }
  return kind;
}
