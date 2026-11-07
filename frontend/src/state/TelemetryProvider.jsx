import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { logsApi, serversApi, transactionsApi } from '../api/client';

export const POLL_INTERVAL_MS = 4000;

const TelemetryContext = createContext({
  stats: null,
  txStats: null,
  servers: [],
  version: 0,
  refreshAll: () => {},
  loadServers: () => {},
});

/** Polls only while the browser tab is visible (no background load from idle NOC screens). */
export function useVisiblePolling(callback, intervalMs, enabled = true) {
  const saved = useRef(callback);
  saved.current = callback;
  useEffect(() => {
    if (!enabled) return undefined;
    const tick = () => {
      if (typeof document === 'undefined' || document.visibilityState !== 'hidden') saved.current();
    };
    const id = setInterval(tick, intervalMs);
    const onVisible = () => {
      if (document.visibilityState === 'visible') saved.current();
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      clearInterval(id);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [intervalMs, enabled]);
}

/**
 * Shared, polled telemetry used by the shell and several pages: log stats, transaction stats and
 * server nodes. `version` increments on every manual refresh so page-level queries can reload too.
 */
export function TelemetryProvider({ enabled, children }) {
  const [stats, setStats] = useState(null);
  const [txStats, setTxStats] = useState(null);
  const [servers, setServers] = useState([]);
  const [version, setVersion] = useState(0);

  const loadStats = useCallback(async () => {
    try {
      const [logRes, txRes] = await Promise.all([
        logsApi.getStats(),
        transactionsApi.getStats().catch(() => ({ data: null })),
      ]);
      setStats(logRes.data);
      if (txRes?.data) setTxStats(txRes.data);
    } catch (err) {
      console.error('Failed to load stats', err);
    }
  }, []);

  const loadServers = useCallback(async () => {
    try {
      const res = await serversApi.getServers();
      setServers(Array.isArray(res.data) ? res.data : []);
    } catch (err) {
      console.error('Failed to load servers', err);
    }
  }, []);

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
      return;
    }
    loadStats();
    loadServers();
  }, [enabled, loadStats, loadServers]);

  useVisiblePolling(
    () => {
      loadStats();
      loadServers();
    },
    POLL_INTERVAL_MS,
    enabled
  );

  const value = useMemo(
    () => ({ stats, txStats, servers, version, refreshAll, loadServers }),
    [stats, txStats, servers, version, refreshAll, loadServers]
  );
  return <TelemetryContext.Provider value={value}>{children}</TelemetryContext.Provider>;
}

export function useTelemetry() {
  return useContext(TelemetryContext);
}
