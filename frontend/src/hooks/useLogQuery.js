import { useCallback, useEffect, useRef, useState } from 'react';
import { logsApi } from '../api/client';
import { POLL_INTERVAL_MS, useTelemetry, useVisiblePolling } from '../state/TelemetryProvider';

export const LOG_PAGE_SIZE = 20;

export const DEFAULT_LOG_FILTERS = Object.freeze({
  mode: 'ALL',
  serverName: 'ALL',
  logLevel: 'ALL',
  search: '',
  businessOnly: false,
});

/** Translates UI filters into the exact query parameters the /api/logs endpoint understands. */
export function toLogParams(filters, page, size = LOG_PAGE_SIZE) {
  const params = { page, size };
  if (filters.mode === 'ONLINE') params.isOnline = true;
  else if (filters.mode === 'HISTORY') params.isOnline = false;
  if (filters.serverName && filters.serverName !== 'ALL') params.serverName = filters.serverName;
  if (filters.logLevel && filters.logLevel !== 'ALL') params.logLevel = filters.logLevel;
  if (filters.search) params.search = filters.search;
  if (filters.businessOnly) params.businessOnly = true;
  return params;
}

/**
 * Paged, filtered, polled log query. Out-of-order responses are discarded so a slow
 * request can never overwrite newer results.
 */
export function useLogQuery(filters, { size = LOG_PAGE_SIZE, enabled = true, poll = true } = {}) {
  const { version } = useTelemetry();
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ logs: [], totalItems: 0, totalPages: 1 });
  const [loading, setLoading] = useState(false);
  const requestSeq = useRef(0);
  const filterKey = JSON.stringify(filters);

  const load = useCallback(
    async (targetPage, silent) => {
      if (!enabled) return;
      const seq = ++requestSeq.current;
      if (!silent) setLoading(true);
      try {
        const res = await logsApi.getLogs(toLogParams(JSON.parse(filterKey), targetPage, size));
        if (seq !== requestSeq.current) return;
        setData({
          logs: res.data.logs || [],
          totalItems: res.data.totalItems || 0,
          totalPages: res.data.totalPages || 1,
        });
      } catch (err) {
        console.error('Failed to load logs', err);
      } finally {
        if (!silent && seq === requestSeq.current) setLoading(false);
      }
    },
    [enabled, filterKey, size]
  );

  // Filters changed -> back to the first page
  useEffect(() => {
    setPage(0);
    load(0, false);
  }, [load]);

  // Manual "refresh all" from the shell
  useEffect(() => {
    if (version > 0) load(page, true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [version]);

  useVisiblePolling(() => load(page, true), POLL_INTERVAL_MS, enabled && poll);

  const goToPage = useCallback(
    (p) => {
      setPage(p);
      load(p, false);
    },
    [load]
  );

  return { ...data, page, loading, goToPage, reload: () => load(page, false) };
}
