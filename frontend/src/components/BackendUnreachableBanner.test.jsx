import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import BackendUnreachableBanner from './BackendUnreachableBanner';
import { connectivity, LIVENESS_URL } from '../api/connectivity';
import { reportFailure } from '../api/connectivity';

let fetchSpy;
const health = (status, ok = true) => ({ ok, json: async () => ({ status }) });

beforeEach(() => {
  connectivity.reset();
  fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(health('DOWN', false));
});

afterEach(() => {
  fetchSpy.mockRestore();
  vi.useRealTimers();
});

describe('BackendUnreachableBanner', () => {
  it('is hidden while the backend answers, and never shown for 401 / 403 business errors', () => {
    render(<BackendUnreachableBanner />);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    act(() => {
      reportFailure({ response: { status: 403, data: { code: 'FORBIDDEN' } } });
      reportFailure({ response: { status: 401, data: { code: 'UNAUTHENTICATED' } } });
    });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('appears on an outage, probes liveness every 10 s and hides itself on recovery', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    render(<BackendUnreachableBanner />);
    act(() => {
      reportFailure({ code: 'ERR_NETWORK', request: {} });
    });
    expect(screen.getByRole('alert')).toHaveTextContent(/cannot reach the nib monitor server/i);
    expect(fetchSpy).not.toHaveBeenCalled();

    await act(() => vi.advanceTimersByTimeAsync(10_000));
    expect(fetchSpy).toHaveBeenCalledTimes(1);
    expect(fetchSpy).toHaveBeenCalledWith(LIVENESS_URL, expect.objectContaining({ credentials: 'omit' }));
    expect(screen.getByRole('alert')).toBeInTheDocument();

    fetchSpy.mockResolvedValue(health('UP'));
    await act(() => vi.advanceTimersByTimeAsync(10_000));
    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument());
    expect(connectivity.isReachable()).toBe(true);
    const calls = fetchSpy.mock.calls.length;
    await act(() => vi.advanceTimersByTimeAsync(30_000));
    expect(fetchSpy.mock.calls.length).toBe(calls); // no probing while healthy
  });

  it('"Retry now" checks immediately', async () => {
    const user = userEvent.setup();
    render(<BackendUnreachableBanner />);
    act(() => connectivity.markUnreachable());
    fetchSpy.mockResolvedValue(health('UP'));
    await user.click(screen.getByRole('button', { name: /retry now/i }));
    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument());
    expect(fetchSpy).toHaveBeenCalledTimes(1);
  });
});
