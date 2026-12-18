import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { act, renderHook, waitFor } from '@testing-library/react';
import { useLogQuery, toLogParams, reuseUnchanged, DEFAULT_LOG_FILTERS, SEARCH_DEBOUNCE_MS, SEARCH_POLL_INTERVAL_MS, logQueryErrorMessage } from './useLogQuery';
import { POLL_INTERVAL_MS } from '../state/TelemetryProvider';
import { SEARCH_TOO_BROAD_MESSAGE } from '../api/client';
import { useDebouncedValue } from './useDebouncedValue';
import { logsApi } from '../api/client';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  logsApi: { getLogs: vi.fn() },
}));

const OK = { data: { logs: [{ id: 1, message: 'a' }], totalItems: 1, totalPages: 1 } };
const calls = () => logsApi.getLogs.mock.calls.map((c) => c[0]);
const searches = () => calls().map((p) => p.search);
const advance = (ms) => act(() => vi.advanceTimersByTimeAsync(ms));

function renderQuery(initial) {
  return renderHook(({ filters }) => useLogQuery(filters), { initialProps: { filters: { ...DEFAULT_LOG_FILTERS, ...initial } } });
}

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  logsApi.getLogs.mockReset();
  logsApi.getLogs.mockResolvedValue(OK);
});

afterEach(() => {
  vi.useRealTimers();
});

describe('useLogQuery — debounced search (300 ms)', () => {
  it('typing fires one request after the pause, not one per keystroke', async () => {
    const { rerender } = renderQuery({});
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(1));

    for (const value of ['T', 'TX', 'TX-', 'TX-1']) {
      rerender({ filters: { ...DEFAULT_LOG_FILTERS, search: value } });
      await advance(100); // faster than the debounce
    }
    expect(logsApi.getLogs).toHaveBeenCalledTimes(1);

    await advance(SEARCH_DEBOUNCE_MS);
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(2));
    expect(searches()).toEqual([undefined, 'TX-1']);
  });

  it('clearing the search applies immediately', async () => {
    const { rerender } = renderQuery({ search: 'TX-1' });
    await waitFor(() => expect(searches()).toEqual(['TX-1']));

    rerender({ filters: { ...DEFAULT_LOG_FILTERS, search: '' } });
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(2));
    expect(calls()[1]).not.toHaveProperty('search');
  });

  it('non-search filters are applied without waiting', async () => {
    const { rerender } = renderQuery({});
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(1));
    rerender({ filters: { ...DEFAULT_LOG_FILTERS, logLevel: 'ERROR' } });
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(2));
    expect(calls()[1]).toEqual({ page: 0, size: 20, logLevel: 'ERROR' });
  });

  it('a change that does not alter the request (Search in without search text) does not refetch', async () => {
    const { rerender } = renderQuery({});
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(1));
    rerender({ filters: { ...DEFAULT_LOG_FILTERS, searchIn: 'CUSTOMER' } });
    await advance(SEARCH_DEBOUNCE_MS * 2);
    expect(logsApi.getLogs).toHaveBeenCalledTimes(1);
  });

  it('the polling interval is created once and not recreated on filter changes', async () => {
    const spy = vi.spyOn(globalThis, 'setInterval');
    const { rerender } = renderQuery({});
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(1));
    const intervalsAfterMount = spy.mock.calls.filter(([, ms]) => ms === 4000).length;
    expect(intervalsAfterMount).toBe(1);

    rerender({ filters: { ...DEFAULT_LOG_FILTERS, logLevel: 'WARN' } });
    rerender({ filters: { ...DEFAULT_LOG_FILTERS, logLevel: 'WARN', mode: 'ONLINE' } });
    rerender({ filters: { ...DEFAULT_LOG_FILTERS, logLevel: 'WARN', mode: 'ONLINE', search: 'abc' } });
    await advance(SEARCH_DEBOUNCE_MS);
    expect(spy.mock.calls.filter(([, ms]) => ms === 4000).length).toBe(1);
    spy.mockRestore();
  });
});

describe('useLogQuery — searchIn, capped totals and errors', () => {
  it('sends a non-default searchIn with the search text', async () => {
    renderQuery({ search: '700012345678', searchIn: 'CUSTOMER' });
    await waitFor(() => expect(calls()[0]).toEqual({ page: 0, size: 20, search: '700012345678', searchIn: 'CUSTOMER' }));
  });

  it('exposes totalCapped from the response', async () => {
    logsApi.getLogs.mockResolvedValue({ data: { logs: [], totalItems: 10000, totalPages: 500, totalCapped: true } });
    const { result } = renderQuery({ search: 'timeout' });
    await waitFor(() => expect(result.current.totalCapped).toBe(true));
    expect(result.current.totalItems).toBe(10000);
  });

  it('a rejected query keeps the last page and exposes the backend reason', async () => {
    const { result, rerender } = renderQuery({});
    await waitFor(() => expect(result.current.logs).toHaveLength(1));
    const spy = vi.spyOn(console, 'error').mockImplementation(() => {});
    logsApi.getLogs.mockRejectedValueOnce({ response: { status: 400, data: { code: 'BAD_REQUEST', message: 'Search terms must have at least 3 characters' } } });
    rerender({ filters: { ...DEFAULT_LOG_FILTERS, search: 'ab' } });
    await advance(SEARCH_DEBOUNCE_MS);
    await waitFor(() => expect(result.current.error).toBe('Search terms must have at least 3 characters'));
    expect(result.current.logs).toHaveLength(1);
    spy.mockRestore();
  });
});

describe('toLogParams', () => {
  it('maps the UI filters, trims search and only sends a non-default searchIn when searching', () => {
    expect(toLogParams(DEFAULT_LOG_FILTERS, 0)).toEqual({ page: 0, size: 20 });
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, search: '  TX-1 ' }, 2)).toEqual({ page: 2, size: 20, search: 'TX-1' });
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, search: 'TX-1', searchIn: 'AUTO' }, 0)).toEqual({ page: 0, size: 20, search: 'TX-1' });
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, search: 'TX-1', searchIn: 'TRANSACTION' }, 0)).toMatchObject({ searchIn: 'TRANSACTION' });
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, search: '', searchIn: 'TEXT' }, 0)).not.toHaveProperty('searchIn');
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, search: 'x', searchIn: 'BOGUS' }, 0)).not.toHaveProperty('searchIn');
  });

  it('sends each end of the date range only once it is set', () => {
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, from: '2026-09-25', to: '2026-09-27' }, 0))
      .toEqual({ page: 0, size: 20, from: '2026-09-25', to: '2026-09-27' });
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, from: '2026-09-25' }, 0))
      .toEqual({ page: 0, size: 20, from: '2026-09-25' });
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, from: '', to: '  ' }, 0)).toEqual({ page: 0, size: 20 });
  });

  it('leaves a leftover range out of a live query, which has no date boxes', () => {
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, mode: 'ONLINE', from: '2026-09-25', to: '2026-09-27' }, 0))
      .toEqual({ page: 0, size: 20, isOnline: true });
    expect(toLogParams({ ...DEFAULT_LOG_FILTERS, mode: 'HISTORY', from: '2026-09-25' }, 0))
      .toEqual({ page: 0, size: 20, isOnline: false, from: '2026-09-25' });
  });
});

describe('reuseUnchanged', () => {
  it('keeps unchanged log objects (and the array itself when nothing changed)', () => {
    const prev = [{ id: 1, m: 'a' }, { id: 2, m: 'b' }];
    const same = reuseUnchanged(prev, [{ id: 1, m: 'a' }, { id: 2, m: 'b' }]);
    expect(same).toBe(prev);

    const changed = reuseUnchanged(prev, [{ id: 3, m: 'c' }, { id: 1, m: 'a' }, { id: 2, m: 'B' }]);
    expect(changed).not.toBe(prev);
    expect(changed[1]).toBe(prev[0]);
    expect(changed[2]).not.toBe(prev[1]);
    expect(changed[2].m).toBe('B');
    expect(reuseUnchanged(prev, undefined)).toEqual([]);
  });
});

describe('useDebouncedValue', () => {
  it('delays updates and applies the immediate predicate at once', async () => {
    const isEmpty = (v) => !v;
    const { result, rerender } = renderHook(({ v }) => useDebouncedValue(v, 300, isEmpty), { initialProps: { v: 'a' } });
    expect(result.current).toBe('a');
    rerender({ v: 'ab' });
    expect(result.current).toBe('a');
    await advance(300);
    expect(result.current).toBe('ab');
    rerender({ v: '' });
    expect(result.current).toBe('');
  });
});

describe('useLogQuery — polling discipline', () => {
  it('polls every 4 s without a search, every 30 s while a search text is active', async () => {
    const { rerender } = renderQuery({});
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(1));
    await advance(POLL_INTERVAL_MS);
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(2));

    rerender({ filters: { ...DEFAULT_LOG_FILTERS, search: 'timeout' } });
    await advance(SEARCH_DEBOUNCE_MS);
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(3));
    await advance(POLL_INTERVAL_MS * 5); // 20 s: no search poll yet
    expect(logsApi.getLogs).toHaveBeenCalledTimes(3);
    await advance(SEARCH_POLL_INTERVAL_MS);
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(4));
    expect(searches().at(-1)).toBe('timeout');
  });

  it('no poll starts while a user-triggered load of the same query is still in flight', async () => {
    const { result } = renderQuery({});
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(1));
    const releases = [];
    logsApi.getLogs.mockImplementation(() => new Promise((resolve) => releases.push(() => resolve(OK))));

    act(() => {
      result.current.reload(); // e.g. Retry / page change that hangs
    });
    expect(logsApi.getLogs).toHaveBeenCalledTimes(2);
    await advance(POLL_INTERVAL_MS * 4);
    expect(logsApi.getLogs).toHaveBeenCalledTimes(2);

    await act(async () => releases.forEach((r) => r()));
    await waitFor(() => expect(result.current.loading).toBe(false));
    logsApi.getLogs.mockResolvedValue(OK);
    await advance(POLL_INTERVAL_MS);
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(3));
  });
});

describe('useLogQuery — over-broad search (422 SEARCH_TOO_BROAD)', () => {
  it('shows the server message and keeps the last good page', async () => {
    const { result, rerender } = renderQuery({});
    await waitFor(() => expect(result.current.logs).toHaveLength(1));

    logsApi.getLogs.mockRejectedValue({
      response: { status: 422, data: { status: 422, code: 'SEARCH_TOO_BROAD', message: 'Search for "customer" matches too many lines; add a node or level filter.' } },
    });
    rerender({ filters: { ...DEFAULT_LOG_FILTERS, search: 'customer' } });
    await advance(SEARCH_DEBOUNCE_MS);
    await waitFor(() => expect(result.current.error).toMatch(/matches too many lines/));
    expect(result.current.logs).toHaveLength(1);
    expect(result.current.loading).toBe(false);
  });

  it('falls back to actionable advice when the 422 has no message', () => {
    expect(logQueryErrorMessage({ response: { status: 422, data: { code: 'SEARCH_TOO_BROAD' } } })).toBe(SEARCH_TOO_BROAD_MESSAGE);
    expect(logQueryErrorMessage({ response: { status: 400, data: { code: 'BAD_REQUEST', message: 'Bad search' } } })).toBe('Bad search');
  });
});
