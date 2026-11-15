import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { logsApi, serversApi, transactionsApi, getErrorMessage } from '../api/client';
import { connectivity } from '../api/connectivity';

export const POLL_INTERVAL_MS = 4000;

const TelemetryContext = createContext({
  stats: null,
  txStats: null,
  servers: [],
  version: 0,
  statsError: null,
  serversError: null,
  refreshAll: () => {},
  loadServers: () => {},
});

/**
 * Polls `callback` every `intervalMs` while the browser tab is visible (no background load from idle NOC
 * screens). Discipline:
 * - a tick is skipped while the previous poll is still in flight (when `callback` returns a promise);
 * - a callback may itself return `undefined` to skip a tick (e.g. a user-triggered load is in flight);
 * - polling pauses while the backend is unreachable (the banner probes its health instead).
 * The interval is created once per `intervalMs`/`enabled` and never recreated by new callbacks.
 */
export function useVisiblePolling(callback, intervalMs, enabled = true) {
  const saved = useRef(callback);
  saved.current = callback;
  useEffect(() => {
    if (!enabled) return undefined;
    let inFlight = false;
    const done = () => {
      inFlight = false;
    };
    const tick = () => {
      if (inFlight || !connectivity.isReachable()) return;
      if (typeof document !== 'undefined' && document.visibilityState === 'hidden') return;
      let result;
      try {
        result = saved.current();
      } catch (err) {
        console.error('Polling callback failed', err);
        return;
      }
      if (result && typeof result.then === 'function') {
        inFlight = true;
        result.then(done, done);
      }
    };
    const id = setInterval(tick, intervalMs);
    const onVisible = () => {
      if (document.visibilityState === 'visible') tick();
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      clearInterval(id);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [intervalMs, enabled]);
}

/** Returns a loader that shares one in-flight promise instead of starting a second identical request. */
function useSingleFlight(load) {
  const pending = useRef(null);
  const saved = useRef(load);
  saved.current = load;
  return useCallback(() => {
    if (pending.current) return pending.current;
    // started synchronously (an async loader runs until its first await) so callers see the request at once
    const p = Promise.resolve(saved.current()).finally(() => {
      pending.current = null;
    });
    pending.current = p;
    return p;
  }, []);
}

/**
 * Shared, polled telemetry used by the shell and several pages: log stats, transaction stats and
 * server nodes. `version` increments on every manual refresh so page-level queries can reload too.
 * A failed refresh keeps the last good data and exposes the reason (`statsError`, `serversError`).
 */
export function TelemetryProvider({ enabled, children }) {
  const [stats, setStats] = useState(null);
  const [txStats, setTxStats] = useState(null);
  const [servers, setServers] = useState([]);
  const [version, setVersion] = useState(0);
  const [statsError, setStatsError] = useState(null);
  const [serversError, setServersError] = useState(null);

  const loadStats = useSingleFlight(async () => {
    try {
      const [logRes, txRes] = await Promise.all([
        logsApi.getStats(),
        transactionsApi.getStats().catch(() => ({ data: null })),
      ]);
      setStats(logRes.data);
      if (txRes?.data) setTxStats(txRes.data);
      setStatsError(null);
    } catch (err) {
      setStatsError(getErrorMessage(err, 'Statistics could not be loaded.'));
      console.error('Failed to load stats', err);
    }
  });

  const loadServers = useSingleFlight(async () => {
    try {
      const res = await serversApi.getServers();
      setServers(Array.isArray(res.data) ? res.data : []);
      setServersError(null);
    } catch (err) {
      setServersError(getErrorMessage(err, 'Server nodes could not be loaded.'));
      console.error('Failed to load servers', err);
    }
  });

  const refreshAll = useCallback(() => {
    if (!enabled) return;
    loadStats();
    loadServers();
    setVersion((v) => v + 1);
  }, [enabled, loadStats, loadServers]);

  useEffect(() => {
    if (!enabled) {
      setStats(null);
      setTxStats(null);
      setServers([]);
      setStatsError(null);
      setServersError(null);
      return;
    }
    loadStats();
    loadServers();
  }, [enabled, loadStats, loadServers]);

  // Back online after an outage: reload everything (pages listen to `version`)
  const refreshRef = useRef(refreshAll);
  refreshRef.current = refreshAll;
  useEffect(() => {
    let wasReachable = connectivity.isReachable();
    return connectivity.subscribe(() => {
      const reachable = connectivity.isReachable();
      if (reachable && !wasReachable) refreshRef.current();
      wasReachable = reachable;
    });
  }, []);

  useVisiblePolling(() => Promise.all([loadStats(), loadServers()]), POLL_INTERVAL_MS, enabled);

  const value = useMemo(
    () => ({ stats, txStats, servers, version, statsError, serversError, refreshAll, loadServers }),
    [stats, txStats, servers, version, statsError, serversError, refreshAll, loadServers]
  );
  return <TelemetryContext.Provider value={value}>{children}</TelemetryContext.Provider>;
}

export function useTelemetry() {
  return useContext(TelemetryContext);
}
