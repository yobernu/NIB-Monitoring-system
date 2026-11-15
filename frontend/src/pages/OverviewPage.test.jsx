import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import OverviewPage from './OverviewPage';
import { logsApi, transactionsApi, ingestionApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

const telemetry = vi.hoisted(() => ({ value: null }));
const workspace = vi.hoisted(() => ({ openTrace: vi.fn(), viewCorrelatedLogs: vi.fn(), openChat: vi.fn(), openChangePassword: vi.fn() }));

vi.mock('../state/TelemetryProvider', () => ({
  POLL_INTERVAL_MS: 4000,
  useTelemetry: () => telemetry.value,
  useVisiblePolling: () => {},
}));
vi.mock('../layout/AppLayout', () => ({ useWorkspace: () => workspace }));
vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  logsApi: { getTimeseries: vi.fn(), getLogs: vi.fn(), uploadLogFile: vi.fn() },
  ingestionApi: { getJob: vi.fn(), listJobs: vi.fn() },
  transactionsApi: { getTimeseries: vi.fn() },
}));

const servers = [
  { name: 'nib-superapp-srv01', ipAddress: '10.10.10.21', status: 'ONLINE', logFormat: 'PIPE_DELIMITED', totalLogCount: 1000, errorLogCount: 0 },
  { name: 'nib-wso2-esb01', ipAddress: '10.10.20.15', status: 'ONLINE', logFormat: 'XML_BRACKETED', totalLogCount: 200, errorLogCount: 20 },
  { name: 'nib-t24-core01', ipAddress: '10.10.30.50', status: 'DEGRADED', logFormat: 'STRUCTURED_TEXT', totalLogCount: 50, errorLogCount: 1 },
];

const baseTelemetry = () => ({
  stats: { totalLogs: 1234, infoCount: 1200, warnCount: 9, errorCount: 5, criticalCount: 2, onlineCount: 34, historicalCount: 1200, activeAlerts: 3 },
  txStats: { totalTransactions: 200, successCount: 150, failedCount: 40, inProgressCount: 10, averageLatencyMs: 420.55 },
  servers,
  version: 0,
  refreshAll: vi.fn(),
  loadServers: vi.fn(),
});

const logPoints = (values) => ({
  data: {
    range: '24h',
    bucket: 'HOUR',
    points: values.map((v, i) => ({ bucketStart: `2026-11-07T${String(i).padStart(2, '0')}:00:00`, info: v, warn: 0, error: 0, critical: 0, total: v })),
  },
});

const render = (persona = PERSONAS.operator) =>
  renderWithProviders(
    <MemoryRouter>
      <OverviewPage />
    </MemoryRouter>,
    { user: persona }
  );

const kpi = (id) => screen.getByTestId(id);

beforeEach(() => {
  telemetry.value = baseTelemetry();
  logsApi.getTimeseries.mockReset();
  logsApi.getTimeseries.mockResolvedValue(logPoints([3, 5]));
  transactionsApi.getTimeseries.mockReset();
  transactionsApi.getTimeseries.mockResolvedValue({
    data: { range: '24h', bucket: 'HOUR', points: [{ bucketStart: '2026-11-07T09:00:00', success: 2, failed: 1, inProgress: 0, total: 3, avgLatencyMs: 300 }] },
  });
  logsApi.getLogs.mockReset();
  logsApi.getLogs.mockResolvedValue({
    data: {
      logs: [
        { id: 1, timestamp: '2026-11-07T09:15:02.123', logLevel: 'ERROR', serverName: 'nib-wso2-esb01', serviceName: 'Mediator', transactionId: 'TX-NIB-1', message: 'Mediation fault' },
        { id: 2, timestamp: '2026-11-07T09:15:01', logLevel: 'INFO', serverName: 'nib-superapp-srv01', serviceName: 'Health', transactionId: null, message: 'heartbeat' },
      ],
      totalItems: 2,
      totalPages: 1,
    },
  });
  logsApi.uploadLogFile.mockReset();
  ingestionApi.getJob.mockReset();
  workspace.openTrace.mockReset();
});

describe('OverviewPage — KPIs', () => {
  it('renders formatted KPI values', async () => {
    render();
    expect(kpi('kpi-total-logs')).toHaveTextContent('1,234');
    expect(kpi('kpi-total-logs')).toHaveTextContent('34 live · 1,200 historical');
    expect(kpi('kpi-errors')).toHaveTextContent('7');
    expect(kpi('kpi-errors')).toHaveTextContent('2 critical');
    expect(kpi('kpi-alerts')).toHaveTextContent('3');
    expect(kpi('kpi-transactions')).toHaveTextContent('200');
    expect(kpi('kpi-transactions')).toHaveTextContent('75.0% success rate');
    expect(kpi('kpi-latency')).toHaveTextContent('420.6 ms');
    expect(kpi('kpi-servers')).toHaveTextContent('2 / 3');
    await screen.findByText('TX-NIB-1');
  });

  it('users without ALERTS_MANAGE see Warnings instead of Active alerts', async () => {
    render(PERSONAS.support);
    expect(screen.queryByTestId('kpi-alerts')).not.toBeInTheDocument();
    expect(kpi('kpi-warnings')).toHaveTextContent('9');
    await screen.findByText('TX-NIB-1');
  });

  it('never renders NaN / undefined when telemetry has not loaded yet', async () => {
    telemetry.value = { ...baseTelemetry(), stats: null, txStats: null, servers: [] };
    const { container } = render();
    expect(kpi('kpi-total-logs')).toHaveTextContent('0');
    expect(kpi('kpi-transactions')).toHaveTextContent('No transactions yet');
    expect(kpi('kpi-servers')).toHaveTextContent('0 / 0');
    await screen.findByText('TX-NIB-1');
    expect(container.textContent).not.toMatch(/NaN|undefined/);
  });
});

describe('OverviewPage — trend charts', () => {
  it('loads both series for the default 24h range and renders the log table summary', async () => {
    render();
    expect(await screen.findByRole('table', { name: 'Log events per hour' })).toBeInTheDocument();
    expect(logsApi.getTimeseries).toHaveBeenCalledWith('24h');
    expect(transactionsApi.getTimeseries).toHaveBeenCalledWith('24h');
    expect(screen.getByRole('figure', { name: /avg latency trend/i })).toHaveTextContent('latest 300 ms');
  });

  it('shows "No activity in this range" when every bucket is empty', async () => {
    logsApi.getTimeseries.mockResolvedValue(logPoints([0, 0, 0]));
    render();
    expect(await screen.findByText('No activity in this range')).toBeInTheDocument();
  });

  it('a failed trend shows an error with Retry while the rest of the page keeps working', async () => {
    const user = userEvent.setup();
    logsApi.getTimeseries.mockImplementation(async () => {
      throw { response: { status: 500, data: { message: 'Aggregation failed' } } };
    });
    render();
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('The log volume trend could not be loaded');
    expect(alert).toHaveTextContent('Aggregation failed');
    expect(kpi('kpi-total-logs')).toHaveTextContent('1,234');

    logsApi.getTimeseries.mockReset().mockResolvedValue(logPoints([3, 4]));
    await user.click(within(alert).getByRole('button', { name: 'Retry' }));
    expect(await screen.findByRole('table', { name: 'Log events per hour' })).toBeInTheDocument();
    expect(screen.queryByText('The log volume trend could not be loaded')).not.toBeInTheDocument();
  });

  it('dashboard statistics that fail to load are reported with Retry (refreshes all telemetry)', async () => {
    const user = userEvent.setup();
    telemetry.value = { ...baseTelemetry(), stats: null, txStats: null, servers: [], statsError: 'Statistics could not be loaded.' };
    render();
    const alert = (await screen.findAllByRole('alert')).find((a) => a.textContent.includes('Dashboard data could not be loaded'));
    expect(alert).toHaveTextContent('Statistics could not be loaded.');
    await user.click(within(alert).getByRole('button', { name: 'Retry' }));
    expect(telemetry.value.refreshAll).toHaveBeenCalled();
  });

  it('switching the range re-requests both series with that range', async () => {
    const user = userEvent.setup();
    render();
    await screen.findByRole('table', { name: 'Log events per hour' });
    await user.click(screen.getByRole('radio', { name: '7d' }));
    await waitFor(() => expect(logsApi.getTimeseries).toHaveBeenLastCalledWith('7d'));
    expect(transactionsApi.getTimeseries).toHaveBeenLastCalledWith('7d');
    expect(screen.getByRole('radiogroup', { name: 'Time range' })).toBeInTheDocument();
  });
});

describe('OverviewPage — infrastructure & recent activity', () => {
  it('lists each node with status and error rate and links to /servers', async () => {
    render();
    const panel = screen.getByRole('heading', { name: 'Infrastructure health' }).closest('section');
    expect(within(panel).getByText('2 of 3 nodes online')).toBeInTheDocument();
    expect(within(panel).getByRole('meter', { name: 'nib-wso2-esb01 error rate' })).toHaveAttribute('aria-valuenow', '10');
    expect(within(panel).getByText('DEGRADED')).toBeInTheDocument();
    expect(within(panel).getByRole('link', { name: /manage servers/i })).toHaveAttribute('href', '/servers');
    await screen.findByText('TX-NIB-1');
  });

  it('shows the latest 8 logs; a transaction id opens the trace', async () => {
    const user = userEvent.setup();
    render();
    await user.click(await screen.findByRole('button', { name: 'TX-NIB-1' }));
    expect(workspace.openTrace).toHaveBeenCalledWith('TX-NIB-1');
    expect(logsApi.getLogs).toHaveBeenCalledWith({ page: 0, size: 8 });
    expect(screen.getByRole('link', { name: /view all logs/i })).toHaveAttribute('href', '/logs');
    expect(screen.getByText('2026-11-07 09:15:02')).toBeInTheDocument();
  });

  it('shows an empty state when no logs exist', async () => {
    logsApi.getLogs.mockResolvedValue({ data: { logs: [], totalItems: 0, totalPages: 1 } });
    render();
    expect(await screen.findByText('No log events yet')).toBeInTheDocument();
  });
});

describe('OverviewPage — upload (SERVERS_MANAGE)', () => {
  it.each([
    ['support', PERSONAS.support],
    ['auditor', PERSONAS.auditor],
  ])('%s cannot see Upload log', async (_n, persona) => {
    render(persona);
    expect(screen.queryByRole('button', { name: /upload log/i })).not.toBeInTheDocument();
    await screen.findByText('TX-NIB-1');
  });

  it('operator uploads a file to an explicitly chosen node and follows the queued job to completion', async () => {
    logsApi.uploadLogFile.mockResolvedValue({ status: 202, data: { jobId: 3, status: 'QUEUED', serverName: 'nib-t24-core01', fileName: 't24.log', message: 'Queued' } });
    ingestionApi.getJob.mockResolvedValue({
      data: { id: 3, source: 'UPLOAD', fileName: 't24.log', serverName: 'nib-t24-core01', status: 'COMPLETED', progressPercent: 100, ingestedCount: 3, skippedCount: 0, durationMs: 40 },
    });
    const user = userEvent.setup();
    render();
    await user.click(screen.getByRole('button', { name: /upload log/i }));

    const dialog = screen.getByRole('dialog', { name: 'Upload log file' });
    const node = within(dialog).getByLabelText(/target node for log upload/i);
    expect(node).toHaveValue('nib-superapp-srv01');
    await user.selectOptions(node, 'nib-t24-core01');
    const submit = within(dialog).getByRole('button', { name: 'Upload' });
    expect(submit).toBeDisabled();

    const file = new File(['2026-10-01 10:00:00 [INFO] nib-t24-core01 Core: ok'], 't24.log', { type: 'text/plain' });
    await user.upload(within(dialog).getByLabelText(/log file/i), file);
    await user.click(submit);

    await waitFor(() => expect(logsApi.uploadLogFile).toHaveBeenCalledWith(file, 'nib-t24-core01'));
    // The job is polled (1 s) until it completes; then telemetry is refreshed
    expect(await screen.findByText('t24.log: ingested 3 log entries into nib-t24-core01.', {}, { timeout: 3000 })).toBeInTheDocument();
    expect(ingestionApi.getJob).toHaveBeenCalledWith(3);
    expect(telemetry.value.refreshAll).toHaveBeenCalled();
    await user.click(screen.getByRole('button', { name: 'Done' }));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Upload log file' })).not.toBeInTheDocument());
  });

  it('a failed upload keeps the dialog open and shows the backend message', async () => {
    logsApi.uploadLogFile.mockImplementation(async () => {
      throw { response: { data: { message: 'Only .log and .txt files can be uploaded' } } };
    });
    const user = userEvent.setup();
    render();
    await user.click(screen.getByRole('button', { name: /upload log/i }));
    const dialog = screen.getByRole('dialog', { name: 'Upload log file' });
    await user.upload(within(dialog).getByLabelText(/log file/i), new File(['x'], 'x.log'));
    await user.click(within(dialog).getByRole('button', { name: 'Upload' }));
    expect(await screen.findByText('Upload failed: Only .log and .txt files can be uploaded')).toBeInTheDocument();
    expect(screen.getByRole('dialog', { name: 'Upload log file' })).toBeInTheDocument();
  });
});
