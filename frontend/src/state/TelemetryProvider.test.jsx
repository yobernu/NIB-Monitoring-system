import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { act, render, renderHook, screen, waitFor } from '@testing-library/react';
import { TelemetryProvider, useTelemetry, useVisiblePolling, POLL_INTERVAL_MS } from './TelemetryProvider';
import { connectivity } from '../api/connectivity';
import { logsApi, serversApi, transactionsApi } from '../api/client';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  logsApi: { getStats: vi.fn() },
  serversApi: { getServers: vi.fn() },
  transactionsApi: { getStats: vi.fn() },
}));

const advance = (ms) => act(() => vi.advanceTimersByTimeAsync(ms));

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  connectivity.reset();
  logsApi.getStats.mockReset().mockResolvedValue({ data: { totalLogs: 7 } });
  transactionsApi.getStats.mockReset().mockResolvedValue({ data: { totalTransactions: 2 } });
  serversApi.getServers.mockReset().mockResolvedValue({ data: [{ name: 'nib-wso2-esb01' }] });
});

afterEach(() => {
  vi.useRealTimers();
  connectivity.reset();
});

describe('useVisiblePolling — polling discipline', () => {
  it('never starts a poll while the previous one is still in flight', async () => {
    const pending = [];
    const callback = vi.fn(() => new Promise((resolve) => pending.push(resolve)));
    renderHook(() => useVisiblePolling(callback, 1000));

    await advance(1000);
    expect(callback).toHaveBeenCalledTimes(1);
    await advance(3000); // three more ticks while the first request hangs
    expect(callback).toHaveBeenCalledTimes(1);

    await act(async () => pending[0]());
    await advance(1000);
    expect(callback).toHaveBeenCalledTimes(2);
  });

  it('a rejected poll releases the guard (and does not leak an unhandled rejection)', async () => {
    const callback = vi.fn(() => Promise.reject(new Error('boom')));
    renderHook(() => useVisiblePolling(callback, 1000));
    await advance(1000);
    await advance(1000);
    expect(callback).toHaveBeenCalledTimes(2);
  });

  it('a callback may skip a tick by returning undefined', async () => {
    const callback = vi.fn(() => undefined);
    renderHook(() => useVisiblePolling(callback, 1000));
    await advance(3000);
    expect(callback).toHaveBeenCalledTimes(3);
  });

  it('pauses while the backend is unreachable and resumes afterwards', async () => {
    const callback = vi.fn(() => Promise.resolve());
    renderHook(() => useVisiblePolling(callback, 1000));
    act(() => connectivity.markUnreachable());
    await advance(5000);
    expect(callback).not.toHaveBeenCalled();
    act(() => connectivity.markReachable());
    await advance(1000);
    expect(callback).toHaveBeenCalledTimes(1);
  });

  it('does not poll a hidden tab', async () => {
    const callback = vi.fn(() => Promise.resolve());
    const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
    renderHook(() => useVisiblePolling(callback, 1000));
    await advance(3000);
    expect(callback).not.toHaveBeenCalled();
    visibility.mockRestore();
  });
});

function Probe() {
  const t = useTelemetry();
  return (
    <div>
      <span data-testid="total">{t.stats?.totalLogs ?? '-'}</span>
      <span data-testid="stats-error">{t.statsError || ''}</span>
      <span data-testid="servers">{t.servers.length}</span>
      <button type="button" onClick={t.refreshAll}>refresh</button>
    </div>
  );
}

describe('TelemetryProvider', () => {
  it('a failed refresh keeps the last good statistics and exposes the reason', async () => {
    render(<TelemetryProvider enabled><Probe /></TelemetryProvider>);
    await waitFor(() => expect(screen.getByTestId('total')).toHaveTextContent('7'));

    logsApi.getStats.mockRejectedValue({ response: { status: 500, data: { message: 'Stats unavailable' } } });
    await advance(POLL_INTERVAL_MS);
    await waitFor(() => expect(screen.getByTestId('stats-error')).toHaveTextContent('Stats unavailable'));
    expect(screen.getByTestId('total')).toHaveTextContent('7');

    logsApi.getStats.mockResolvedValue({ data: { totalLogs: 9 } });
    await advance(POLL_INTERVAL_MS);
    await waitFor(() => expect(screen.getByTestId('total')).toHaveTextContent('9'));
    expect(screen.getByTestId('stats-error')).toBeEmptyDOMElement();
  });

  it('does not issue a second stats request while one is in flight', async () => {
    let release;
    logsApi.getStats.mockImplementation(() => new Promise((resolve) => { release = () => resolve({ data: { totalLogs: 1 } }); }));
    render(<TelemetryProvider enabled><Probe /></TelemetryProvider>);
    expect(logsApi.getStats).toHaveBeenCalledTimes(1);
    act(() => screen.getByRole('button', { name: 'refresh' }).click());
    await advance(POLL_INTERVAL_MS * 3);
    expect(logsApi.getStats).toHaveBeenCalledTimes(1);
    await act(async () => release());
    await advance(POLL_INTERVAL_MS);
    expect(logsApi.getStats).toHaveBeenCalledTimes(2);
  });

  it('reloads everything when the backend comes back after an outage', async () => {
    render(<TelemetryProvider enabled><Probe /></TelemetryProvider>);
    await waitFor(() => expect(logsApi.getStats).toHaveBeenCalledTimes(1));
    act(() => connectivity.markUnreachable());
    await advance(POLL_INTERVAL_MS * 3);
    expect(logsApi.getStats).toHaveBeenCalledTimes(1); // paused
    act(() => connectivity.markReachable());
    await waitFor(() => expect(logsApi.getStats).toHaveBeenCalledTimes(2));
    expect(serversApi.getServers).toHaveBeenCalledTimes(2);
  });
});
