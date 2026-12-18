import { useCallback, useEffect, useRef, useState } from 'react';
import { logsApi, getErrorMessage, getErrorCode, SEARCH_TOO_BROAD_MESSAGE } from '../api/client';
import { POLL_INTERVAL_MS, useTelemetry, useVisiblePolling } from '../state/TelemetryProvider';
import { useDebouncedValue } from './useDebouncedValue';

export const LOG_PAGE_SIZE = 20;

/** Typing in the search box only queries the backend once the user pauses for this long. */
export const SEARCH_DEBOUNCE_MS = 300;

/** While a search text is active the results are refreshed every 30 s instead of every poll (4 s). */
export const SEARCH_POLL_INTERVAL_MS = 30_000;

/** Message for a failed log query; an over-broad search (422 SEARCH_TOO_BROAD) gets actionable advice. */
export function logQueryErrorMessage(err) {
  if (getErrorCode(err) === 'SEARCH_TOO_BROAD') {
    const msg = err?.response?.data?.message;
    return typeof msg === 'string' && msg.trim() ? msg : SEARCH_TOO_BROAD_MESSAGE;
  }
  return getErrorMessage(err, 'Logs could not be loaded.');
}

/** Search strategies understood by GET /api/logs (`searchIn`). AUTO is the server default. */
export const SEARCH_IN = Object.freeze({
  AUTO: 'AUTO',
  TEXT: 'TEXT',
  TRANSACTION: 'TRANSACTION',
  CUSTOMER: 'CUSTOMER',
});

export const DEFAULT_LOG_FILTERS = Object.freeze({
  mode: 'ALL',
  serverName: 'ALL',
  channel: 'ALL',
  logLevel: 'ALL',
  from: '',
  to: '',
  search: '',
  searchIn: SEARCH_IN.AUTO,
  businessOnly: false,
});

/** Translates UI filters into the exact query parameters the /api/logs endpoint understands. */
export function toLogParams(filters, page, size = LOG_PAGE_SIZE) {
  const params = { page, size };
  if (filters.mode === 'ONLINE') params.isOnline = true;
  else if (filters.mode === 'HISTORY') params.isOnline = false;
  if (filters.serverName && filters.serverName !== 'ALL') params.serverName = filters.serverName;
  if (filters.logLevel && filters.logLevel !== 'ALL') params.logLevel = filters.logLevel;
  if (filters.channel && filters.channel !== 'ALL') params.channel = filters.channel;
  // Date range: sent as written (yyyy-mm-dd from the date inputs). Both ends are inclusive and a plain date
  // covers the whole day, so the user does not have to think about the last second of the last day.
  // Online mode is what is arriving now and offers no date boxes, so a range left over from another mode is
  // not sent either: what the page shows and what it asked for stay the same thing.
  const from = filters.mode === 'ONLINE' || typeof filters.from !== 'string' ? '' : filters.from.trim();
  const to = filters.mode === 'ONLINE' || typeof filters.to !== 'string' ? '' : filters.to.trim();
  if (from) params.from = from;
  if (to) params.to = to;
  const search = typeof filters.search === 'string' ? filters.search.trim() : '';
  if (search) {
    params.search = search;
    // AUTO is the backend default; only send an explicit, non-default strategy
    if (filters.searchIn && filters.searchIn !== SEARCH_IN.AUTO && SEARCH_IN[filters.searchIn]) {
      params.searchIn = filters.searchIn;
    }
  }
  if (filters.businessOnly) params.businessOnly = true;
  return params;
}

const isBlank = (value) => !value || !String(value).trim();

const EMPTY_RESULT = { logs: [], totalItems: 0, totalPages: 1, totalCapped: false };

/**
 * Keeps the previous object for every log whose content did not change, so memoised table rows skip
 * re-rendering when a poll returns the same page again.
 */
export function reuseUnchanged(previous, next) {
  if (!Array.isArray(next)) return [];
  if (!Array.isArray(previous) || previous.length === 0) return next;
  const byId = new Map(previous.map((log) => [log?.id, log]));
  let identical = previous.length === next.length;
  const merged = next.map((log, i) => {
    const old = byId.get(log?.id);
    const keep = old !== undefined && JSON.stringify(old) === JSON.stringify(log) ? old : log;
    if (keep !== previous[i]) identical = false;
    return keep;
  });
  return identical ? previous : merged;
}

/**
 * Paged, filtered, polled log query.
 * - the search text is debounced (one request after the user pauses; clearing applies immediately);
 * - a request is only made when the effective API parameters change;
 * - out-of-order responses are discarded so a slow request can never overwrite newer results;
 * - the polling interval is created once and is not recreated when filters change;
 * - a poll never starts while another request of this query is in flight, and with an active search
 *   text the page refreshes every 30 s instead of every 4 s;
 * - a failed load keeps the last good page and exposes `error` (a 422 SEARCH_TOO_BROAD gets advice).
 */
export function useLogQuery(filters, { size = LOG_PAGE_SIZE, enabled = true, poll = true } = {}) {
  const { version } = useTelemetry();
  const [page, setPage] = useState(0);
  const [data, setData] = useState(EMPTY_RESULT);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const requestSeq = useRef(0);
  const inFlight = useRef(0);

  const search = useDebouncedValue(filters?.search || '', SEARCH_DEBOUNCE_MS, isBlank);
  // The effective request (minus paging) — identical params never trigger a new request
  const paramsKey = JSON.stringify(toLogParams({ ...DEFAULT_LOG_FILTERS, ...filters, search }, 0, size));

  const load = useCallback(
    async (targetPage, silent) => {
      if (!enabled) return;
      const seq = ++requestSeq.current;
      if (!silent) setLoading(true);
      inFlight.current += 1;
      try {
        const params = { ...JSON.parse(paramsKey), page: targetPage };
        const res = await logsApi.getLogs(params);
        if (seq !== requestSeq.current) return;
        setData((prev) => ({
          logs: reuseUnchanged(prev.logs, res.data.logs || []),
          totalItems: res.data.totalItems || 0,
          totalPages: res.data.totalPages || 1,
          totalCapped: res.data.totalCapped === true,
        }));
        setError(null);
      } catch (err) {
        if (seq !== requestSeq.current) return;
        // Keep the last good page on screen; surface why the new query failed (e.g. invalid search)
        if (!silent) setError(logQueryErrorMessage(err));
        console.error('Failed to load logs', err);
      } finally {
        inFlight.current -= 1;
        // The newest request ends the spinner, even a background refresh that superseded a user's request
        if (seq === requestSeq.current) setLoading(false);
      }
    },
    [enabled, paramsKey]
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

  const searching = typeof search === 'string' && search.trim() !== '';
  useVisiblePolling(
    () => (inFlight.current > 0 ? undefined : load(page, true)),
    searching ? SEARCH_POLL_INTERVAL_MS : POLL_INTERVAL_MS,
    enabled && poll
  );

  const goToPage = useCallback(
    (p) => {
      setPage(p);
      load(p, false);
    },
    [load]
  );

  return { ...data, page, loading, error, goToPage, reload: () => load(page, false) };
}
