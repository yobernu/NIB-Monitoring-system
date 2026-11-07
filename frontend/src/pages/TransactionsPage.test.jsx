import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import TransactionsPage from './TransactionsPage';
import { transactionsApi } from '../api/client';
import { renderWithProviders } from '../test/utils';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  transactionsApi: { getTransactions: vi.fn(), getStats: vi.fn(), getCorrelatedLogs: vi.fn() },
}));

const workspace = { openTrace: vi.fn(), viewCorrelatedLogs: vi.fn(), openChat: vi.fn(), openChangePassword: vi.fn() };
vi.mock('../layout/AppLayout', () => ({ useWorkspace: () => workspace }));

describe('TransactionsPage (/transactions)', () => {
  beforeEach(() => {
    transactionsApi.getTransactions.mockReset();
    transactionsApi.getStats.mockReset();
    transactionsApi.getTransactions.mockResolvedValue({
      data: {
        transactions: [{ id: 1, transactionId: 'TX-NIB-10001', status: 'SUCCESS', amount: 10, currency: 'ETB', hopCount: 3 }],
        currentPage: 0, totalPages: 1, totalItems: 1,
      },
    });
    transactionsApi.getStats.mockResolvedValue({ data: { totalTransactions: 1, successCount: 1, failedCount: 0, averageLatencyMs: 12 } });
  });

  it('Trace opens the shared trace sheet and Logs jumps to the correlated logs', async () => {
    const user = userEvent.setup();
    renderWithProviders(<TransactionsPage />);
    await screen.findByText('TX-NIB-10001');
    await user.click(screen.getByRole('button', { name: 'Trace' }));
    await user.click(screen.getByRole('button', { name: 'Logs' }));
    expect(workspace.openTrace).toHaveBeenCalledWith('TX-NIB-10001');
    expect(workspace.viewCorrelatedLogs).toHaveBeenCalledWith('TX-NIB-10001');
  });

  it('has a page description and no page-level h1', async () => {
    renderWithProviders(<TransactionsPage />);
    await screen.findByText('TX-NIB-10001');
    expect(screen.getByText(/multi-hop payment journeys/i)).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 1 })).not.toBeInTheDocument();
  });
});
