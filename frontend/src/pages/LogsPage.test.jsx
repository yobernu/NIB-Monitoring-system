import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import LogsPage from './LogsPage';
import { logsApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  logsApi: { getLogs: vi.fn(), unmask: vi.fn(), getChannels: vi.fn().mockResolvedValue({ data: [] }) },
}));

const workspace = { openTrace: vi.fn(), viewCorrelatedLogs: vi.fn(), openChat: vi.fn(), openChangePassword: vi.fn() };
vi.mock('../layout/AppLayout', () => ({ useWorkspace: () => workspace }));

const LOG = {
  id: 1, timestamp: '2026-10-01T10:15:30.1', logLevel: 'INFO', serverName: 'nib-superapp-srv01',
  serviceName: 'TransferService', transactionId: 'TX-1', accountNumber: '7000****5678', message: 'Transfer ok', isOnline: true,
};

function LocationProbe() {
  const location = useLocation();
  return <output data-testid="location">{location.pathname + location.search}</output>;
}

function renderAt(url) {
  const user = userEvent.setup();
  renderWithProviders(
    <MemoryRouter initialEntries={[url]}>
      <Routes>
        <Route path="/logs" element={<><LogsPage /><LocationProbe /></>} />
      </Routes>
    </MemoryRouter>,
    { user: PERSONAS.operator }
  );
  return user;
}

const lastParams = () => logsApi.getLogs.mock.calls.at(-1)[0];

describe('LogsPage (/logs)', () => {
  beforeEach(() => {
    logsApi.getLogs.mockReset();
    logsApi.getLogs.mockResolvedValue({ data: { logs: [LOG], totalItems: 1, totalPages: 1, currentPage: 0 } });
  });

  it('pre-fills the search filter from ?search= and queries with it', async () => {
    renderAt('/logs?search=TX-1');
    expect(screen.getByRole('searchbox', { name: 'Search logs' })).toHaveValue('TX-1');
    await waitFor(() => expect(lastParams()).toEqual({ page: 0, size: 20, search: 'TX-1' }));
    expect(await screen.findByText('Transfer ok')).toBeInTheDocument();
  });

  it('typing updates the URL (bookmarkable) and clearing removes the parameter', async () => {
    const user = renderAt('/logs?search=TX-1');
    const box = screen.getByRole('searchbox', { name: 'Search logs' });
    await user.type(box, 'X');
    expect(screen.getByTestId('location')).toHaveTextContent('/logs?search=TX-1X');
    await waitFor(() => expect(lastParams()).toMatchObject({ search: 'TX-1X' }));

    await user.clear(box);
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/logs$/);
    await waitFor(() => expect(lastParams()).not.toHaveProperty('search'));
  });

  it('typing quickly sends one debounced request, never one per keystroke', async () => {
    const user = renderAt('/logs?search=TX-1');
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledTimes(1));
    await user.type(screen.getByRole('searchbox', { name: 'Search logs' }), '234');
    await waitFor(() => expect(lastParams()).toMatchObject({ search: 'TX-1234' }));
    const searched = logsApi.getLogs.mock.calls.map(([p]) => p.search);
    expect(searched).toEqual(['TX-1', 'TX-1234']);
  });

  it('mode and business filters are translated into API parameters', async () => {
    const user = renderAt('/logs');
    await waitFor(() => expect(lastParams()).toEqual({ page: 0, size: 20 }));
    await user.click(screen.getByRole('radio', { name: 'History' }));
    await waitFor(() => expect(lastParams()).toMatchObject({ isOnline: false }));
    await user.click(screen.getByRole('switch', { name: /business transactions only/i }));
    await waitFor(() => expect(lastParams()).toMatchObject({ isOnline: false, businessOnly: true }));
  });

  it('clicking a transaction id opens the shared trace sheet', async () => {
    const user = renderAt('/logs');
    await user.click(await screen.findByRole('button', { name: 'TX-1' }));
    expect(workspace.openTrace).toHaveBeenCalledWith('TX-1');
  });

  it('renders no page-level h1 (the top bar owns it)', () => {
    renderAt('/logs');
    expect(screen.queryByRole('heading', { level: 1 })).not.toBeInTheDocument();
  });
});
