import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import TransactionLedger from './TransactionLedger';
import TransactionModal from './TransactionModal';
import { transactionsApi } from '../api/client';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  transactionsApi: {
    getTransactions: vi.fn(),
    getStats: vi.fn(),
    getCorrelatedLogs: vi.fn(),
  },
}));

const page = (txs, extra = {}) => ({
  data: { transactions: txs, currentPage: 0, totalPages: 1, totalItems: txs.length, ...extra },
});

const txOk = { id: 1, transactionId: 'TX-NIB-10001', status: 'SUCCESS', amount: 2500, currency: 'ETB', startTime: '2026-10-01T10:15:30', hopCount: 3, totalLatencyMs: 800 };
const txFail = { id: 2, transactionId: 'TX-NIB-10003', status: 'FAILED', amount: 50000, currency: 'ETB', startTime: '2026-10-01T10:17:00', hopCount: 2, failureReason: 'Insufficient Funds' };

beforeEach(() => {
  transactionsApi.getTransactions.mockReset().mockResolvedValue(page([txOk, txFail]));
  transactionsApi.getStats.mockReset().mockResolvedValue({ data: { totalTransactions: 2, successCount: 1, failedCount: 1, averageLatencyMs: 420 } });
  transactionsApi.getCorrelatedLogs.mockReset().mockResolvedValue({ data: [] });
});

describe('TransactionLedger (FR-2.3)', () => {
  it('loads page 0 (size 15) on mount and renders rows', async () => {
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    expect(await screen.findByText('TX-NIB-10001')).toBeInTheDocument();
    expect(screen.getByText('TX-NIB-10003')).toBeInTheDocument();
    expect(transactionsApi.getTransactions).toHaveBeenCalledWith({ page: 0, size: 15 });
  });

  it('KPI strip shows totals, success rate, failures and average latency from /transactions/stats', async () => {
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    await screen.findByText('TX-NIB-10001');
    expect(screen.getByText('Total transactions').closest('div').parentElement).toHaveTextContent('2');
    expect(screen.getByText('50% of all transactions')).toBeInTheDocument();
    expect(screen.getByText('420 ms')).toBeInTheDocument();
  });

  it('rows show status, formatted amount and no fabricated routing data', async () => {
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    const row = (await screen.findByText('TX-NIB-10001')).closest('tr');
    expect(row).toHaveTextContent('SUCCESS');
    expect(row).toHaveTextContent('2,500.00 ETB');
    expect(row).toHaveTextContent('800 ms');
    expect(document.body.textContent).not.toMatch(/CBETETAA|NIBIETAA/);
  });

  it('status filter refetches with status param', async () => {
    const user = userEvent.setup();
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    await screen.findByText('TX-NIB-10001');
    const status = screen.getByRole('combobox', { name: 'Status' });
    expect(status).toHaveDisplayValue('All statuses');
    await user.selectOptions(status, 'FAILED');
    await waitFor(() => expect(transactionsApi.getTransactions).toHaveBeenLastCalledWith({ page: 0, size: 15, status: 'FAILED' }));
  });

  it('search submits a trimmed term; blank search sends no param', async () => {
    const user = userEvent.setup();
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    await screen.findByText('TX-NIB-10001');
    const box = screen.getByPlaceholderText(/transaction id, ips message id/i);

    await user.type(box, '  TX-NIB-10003  {enter}');
    await waitFor(() => expect(transactionsApi.getTransactions).toHaveBeenLastCalledWith({ page: 0, size: 15, search: 'TX-NIB-10003' }));

    await user.clear(box);
    await user.type(box, '   {enter}');
    await waitFor(() => expect(transactionsApi.getTransactions).toHaveBeenLastCalledWith({ page: 0, size: 15 }));
  });

  it('Trace and Logs buttons hand the transaction id to the parent', async () => {
    const onSelectTx = vi.fn();
    const onViewLogs = vi.fn();
    const user = userEvent.setup();
    render(<TransactionLedger onSelectTx={onSelectTx} onViewLogs={onViewLogs} />);
    await screen.findByText('TX-NIB-10001');
    await user.click(screen.getAllByRole('button', { name: 'Trace' })[0]);
    await user.click(screen.getAllByRole('button', { name: 'Logs' })[1]);
    expect(onSelectTx).toHaveBeenCalledWith('TX-NIB-10001');
    expect(onViewLogs).toHaveBeenCalledWith('TX-NIB-10003');
  });

  it('server-side pagination: Next requests page 1, Previous disabled on first page', async () => {
    transactionsApi.getTransactions.mockResolvedValue(page([txOk], { totalPages: 3, totalItems: 31 }));
    const user = userEvent.setup();
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    await screen.findByText('TX-NIB-10001');
    expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(transactionsApi.getTransactions).toHaveBeenLastCalledWith({ page: 1, size: 15 }));
  });

  it('shows the empty state', async () => {
    transactionsApi.getTransactions.mockResolvedValue(page([]));
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    expect(await screen.findByText(/no transactions found/i)).toBeInTheDocument();
  });

  it('says honestly that loading failed (not "no transactions") and offers a retry', async () => {
    transactionsApi.getTransactions.mockRejectedValueOnce({ response: { status: 500, data: { message: 'Database unavailable' } } });
    vi.spyOn(console, 'error').mockImplementation(() => {});
    const user = userEvent.setup();
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    expect(await screen.findByText('Transactions could not be loaded')).toBeInTheDocument();
    expect(screen.getByText('Database unavailable')).toBeInTheDocument();
    expect(screen.queryByText(/no transactions found/i)).toBeNull();
    await user.click(screen.getByRole('button', { name: /retry/i }));
    expect(await screen.findByText('TX-NIB-10001')).toBeInTheDocument();
  });

  it('shows TIMED_OUT transactions and their response code', async () => {
    transactionsApi.getTransactions.mockResolvedValue(page([{ ...txOk, id: 9, transactionId: 'FT26274ABC12', status: 'TIMED_OUT', responseCode: 'PDNG' }]));
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    expect(await screen.findByText('TIMED OUT')).toBeInTheDocument();
    expect(screen.getByText('PDNG')).toBeInTheDocument();
  });
});

describe('TransactionModal — hop timeline drill-down', () => {
  const trace = {
    transactionId: 'TX-NIB-10001', status: 'SUCCESS', amount: 2500, currency: 'ETB', totalLatencyMs: 800,
    startTime: '2026-10-01T10:15:30', hops: [
      { id: 1, hopOrder: 1, serverName: 'nib-superapp-srv01', serviceName: 'TransferService', status: 'SUCCESS', latencyMs: 12 },
      { id: 2, hopOrder: 2, serverName: 'nib-wso2-esb01', serviceName: 'MediatorService', status: 'SUCCESS', latencyMs: 45 },
      { id: 3, hopOrder: 4, serverName: 'nib-t24-core01', serviceName: 'T24Posting', status: 'FAILED', latencyMs: 180, errorMessage: 'Insufficient Funds' },
    ],
  };

  it('renders every hop with its latency and loads correlated logs', async () => {
    render(<TransactionModal trace={trace} onClose={vi.fn()} onViewCorrelatedLogs={vi.fn()} />);
    expect(screen.getByRole('dialog', { name: 'TX-NIB-10001' })).toHaveAttribute('aria-modal', 'true');
    expect(screen.getByText(/3 hops/i)).toBeInTheDocument();
    expect(screen.getAllByText(/nib-superapp-srv01/).length).toBeGreaterThan(0);
    expect(screen.getAllByText(/nib-t24-core01/).length).toBeGreaterThan(0);
    expect(screen.getByText('12 ms')).toBeInTheDocument();
    expect(screen.getByText('180 ms')).toBeInTheDocument();
    await waitFor(() => expect(transactionsApi.getCorrelatedLogs).toHaveBeenCalledWith('TX-NIB-10001'));
  });

  it('close button, footer Close and Escape all call onClose', async () => {
    const onClose = vi.fn();
    const user = userEvent.setup();
    render(<TransactionModal trace={trace} onClose={onClose} onViewCorrelatedLogs={vi.fn()} />);
    await user.click(screen.getByRole('button', { name: 'Close dialog' }));
    await user.click(screen.getByRole('button', { name: 'Close' }));
    await user.keyboard('{Escape}');
    expect(onClose).toHaveBeenCalledTimes(3);
  });

  it('"View correlated logs" hands the transaction id to the parent', async () => {
    const onViewCorrelatedLogs = vi.fn();
    const user = userEvent.setup();
    render(<TransactionModal trace={trace} onClose={vi.fn()} onViewCorrelatedLogs={onViewCorrelatedLogs} />);
    await user.click(screen.getByRole('button', { name: /view correlated logs/i }));
    expect(onViewCorrelatedLogs).toHaveBeenCalledWith('TX-NIB-10001');
  });

  it('hops are shown in hop order and failed hops show their error', () => {
    const shuffled = { ...trace, hops: [trace.hops[2], trace.hops[0], trace.hops[1]] };
    render(<TransactionModal trace={shuffled} onClose={vi.fn()} onViewCorrelatedLogs={vi.fn()} />);
    const timeline = screen.getByRole('heading', { name: 'Hop timeline' }).closest('section');
    const steps = within(timeline).getAllByRole('listitem');
    expect(steps.map((li) => within(li).getByText(/^nib-/).textContent)).toEqual(['nib-superapp-srv01', 'nib-wso2-esb01', 'nib-t24-core01']);
    expect(within(steps[2]).getByText('Insufficient Funds')).toBeInTheDocument();
    expect(within(steps[2]).getByText('FAILED')).toBeInTheDocument();
  });

  it('missing optional fields render as "—" instead of fabricated values', () => {
    render(<TransactionModal trace={trace} onClose={vi.fn()} onViewCorrelatedLogs={vi.fn()} />);
    expect(document.body.textContent).not.toMatch(/CBETETAA|NIBIETAA|Account Holder|Beneficiary|ISO20022/);
    expect(screen.getAllByText('—').length).toBeGreaterThan(0);
  });

  it('lists correlated log entries', async () => {
    transactionsApi.getCorrelatedLogs.mockResolvedValue({
      data: [{ id: 7, timestamp: '2026-10-01T10:15:30', logLevel: 'INFO', serverName: 'nib-superapp-srv01', serviceName: 'TransferService', message: 'Customer initiated transfer' }],
    });
    render(<TransactionModal trace={trace} onClose={vi.fn()} onViewCorrelatedLogs={vi.fn()} />);
    expect(await screen.findByText('Customer initiated transfer')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /correlated logs/i })).toHaveTextContent('(1)');
  });

  it('handles a trace with no hops', () => {
    expect(() => render(<TransactionModal trace={{ ...trace, hops: [] }} onClose={vi.fn()} onViewCorrelatedLogs={vi.fn()} />)).not.toThrow();
    expect(screen.getByText(/0 hops/i)).toBeInTheDocument();
  });

  it('correlated logs that fail to load show an error with Retry, not "no entries"', async () => {
    transactionsApi.getCorrelatedLogs.mockReset()
      .mockRejectedValueOnce({ response: { status: 500, data: { message: 'logs down' } } })
      .mockResolvedValueOnce({ data: [] });
    const user = userEvent.setup();
    render(<TransactionModal trace={{ ...trace, status: 'TIMED_OUT', failureReason: 'No final status received within 15 minutes.' }} onClose={vi.fn()} />);
    expect(await screen.findByText('Correlated logs could not be loaded')).toBeInTheDocument();
    expect(screen.queryByText('No correlated log entries.')).toBeNull();
    expect(screen.getByText(/returns to “in progress” if more hops arrive/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /retry/i }));
    expect(await screen.findByText('No correlated log entries.')).toBeInTheDocument();
  });
});

describe('TransactionLedger — statistics', () => {
  it('unavailable statistics are shown as unavailable, never as zeros', async () => {
    transactionsApi.getStats.mockRejectedValue({ response: { status: 503, data: { message: 'stats down' } } });
    render(<TransactionLedger onSelectTx={vi.fn()} onViewLogs={vi.fn()} />);
    expect(await screen.findAllByText('Statistics unavailable')).toHaveLength(4);
    expect(screen.queryByText('0 ms')).toBeNull();
    expect(screen.getAllByText('—').length).toBeGreaterThanOrEqual(4);
  });
});
