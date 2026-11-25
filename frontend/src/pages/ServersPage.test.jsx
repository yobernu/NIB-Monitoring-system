import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import ServersPage from './ServersPage';
import { logsApi, serversApi, ingestionApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

const telemetry = vi.hoisted(() => ({ value: null }));
const workspace = vi.hoisted(() => ({ openTrace: vi.fn() }));

vi.mock('../state/TelemetryProvider', () => ({
  POLL_INTERVAL_MS: 4000,
  useTelemetry: () => telemetry.value,
  useVisiblePolling: () => {},
}));
vi.mock('../layout/AppLayout', () => ({ useWorkspace: () => workspace }));
// The log explorer is covered by its own tests; here we only assert what ServersPage passes to it.
vi.mock('../components/LogViewer', () => ({
  default: ({ filters, totalItems, onSelectTx }) => (
    <div data-testid="log-viewer" data-server={filters.serverName} data-total={totalItems}>
      <button type="button" onClick={() => onSelectTx('TX-9')}>trace TX-9</button>
    </div>
  ),
}));
vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  logsApi: { getLogs: vi.fn(), uploadLogFile: vi.fn() },
  serversApi: { updateStatus: vi.fn(), createServer: vi.fn(), updateServer: vi.fn(), deleteServer: vi.fn() },
  ingestionApi: { listJobs: vi.fn(), getJob: vi.fn() },
}));

const servers = [
  { name: 'nib-superapp-srv01', ipAddress: '10.10.10.21', status: 'ONLINE', logFormat: 'PIPE_DELIMITED', totalLogCount: 1000, errorLogCount: 0 },
  { name: 'nib-wso2-esb01', ipAddress: '10.10.20.15', status: 'DEGRADED', logFormat: 'XML_BRACKETED', totalLogCount: 200, errorLogCount: 20 },
];

const render = (persona = PERSONAS.operator) => renderWithProviders(<MemoryRouter><ServersPage /></MemoryRouter>, { user: persona });
const lastLogParams = () => logsApi.getLogs.mock.calls.at(-1)[0];

beforeEach(() => {
  telemetry.value = { stats: null, txStats: null, servers, version: 0, refreshAll: vi.fn(), loadServers: vi.fn() };
  logsApi.getLogs.mockReset();
  logsApi.getLogs.mockResolvedValue({ data: { logs: [], totalItems: 7, totalPages: 1 } });
  serversApi.updateStatus.mockReset();
  serversApi.updateStatus.mockResolvedValue({ data: {} });
  workspace.openTrace.mockReset();
  ingestionApi.listJobs.mockReset();
  ingestionApi.listJobs.mockResolvedValue({ data: { jobs: [], currentPage: 0, totalItems: 0, totalPages: 0 } });
});

describe('ServersPage', () => {
  it('summarises node health and loads logs from all servers', async () => {
    render();
    expect(screen.getByText(/2 core banking nodes · 1 online, 1 degraded, 0 offline/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Logs from all servers' })).toBeInTheDocument();
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalledWith({ page: 0, size: 20 }));
    expect(screen.getByTestId('log-viewer')).toHaveAttribute('data-server', 'ALL');
  });

  it('selecting a card filters the log query to that node; "Show all servers" resets it', async () => {
    const user = userEvent.setup();
    render();
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalled());

    await user.click(within(screen.getByRole('article', { name: 'nib-wso2-esb01' })).getByRole('button', { pressed: false }));
    await waitFor(() => expect(lastLogParams()).toEqual({ page: 0, size: 20, serverName: 'nib-wso2-esb01' }));
    expect(screen.getByRole('heading', { name: 'Logs from nib-wso2-esb01' })).toBeInTheDocument();
    expect(within(screen.getByRole('article', { name: 'nib-wso2-esb01' })).getByRole('button', { pressed: true })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /show all servers/i }));
    await waitFor(() => expect(lastLogParams()).toEqual({ page: 0, size: 20 }));
    expect(screen.queryByRole('button', { name: /show all servers/i })).not.toBeInTheDocument();
  });

  it('status override calls the API, confirms and reloads servers', async () => {
    const user = userEvent.setup();
    render();
    await user.selectOptions(screen.getByRole('combobox', { name: 'Set status of nib-superapp-srv01' }), 'OFFLINE');
    await waitFor(() => expect(serversApi.updateStatus).toHaveBeenCalledWith('nib-superapp-srv01', 'OFFLINE'));
    expect(await screen.findByText('nib-superapp-srv01 marked OFFLINE.')).toBeInTheDocument();
    expect(telemetry.value.loadServers).toHaveBeenCalled();
  });

  it('a failed status override shows the backend error', async () => {
    serversApi.updateStatus.mockImplementation(async () => {
      throw { response: { status: 403, data: { message: 'You do not have permission to perform this action' } } };
    });
    const user = userEvent.setup();
    render();
    await user.selectOptions(screen.getByRole('combobox', { name: 'Set status of nib-superapp-srv01' }), 'OFFLINE');
    expect(await screen.findByText(/Failed to update server status: You do not have permission/)).toBeInTheDocument();
  });

  it('support users get no status override or upload controls', async () => {
    render(PERSONAS.support);
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument();
    expect(screen.queryAllByTitle(/upload log file directly/i)).toHaveLength(0);
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalled());
  });

  it('transaction ids in the log table open the trace', async () => {
    const user = userEvent.setup();
    render();
    await user.click(screen.getByRole('button', { name: 'trace TX-9' }));
    expect(workspace.openTrace).toHaveBeenCalledWith('TX-9');
  });
});

describe('ServersPage — node administration', () => {
  beforeEach(() => {
    serversApi.createServer.mockReset();
    serversApi.updateServer.mockReset();
    serversApi.deleteServer.mockReset();
  });

  it('only administrators see "Add server"', () => {
    const { unmount } = render(PERSONAS.operator);
    expect(screen.queryByRole('button', { name: 'Add server' })).toBeNull();
    unmount();
    render(PERSONAS.admin);
    expect(screen.getByRole('button', { name: 'Add server' })).toBeInTheDocument();
  });

  it('registering a node refreshes the node list', async () => {
    serversApi.createServer.mockResolvedValue({ data: {} });
    const user = userEvent.setup();
    render(PERSONAS.admin);
    await user.click(screen.getByRole('button', { name: 'Add server' }));
    const dialog = screen.getByRole('dialog', { name: 'Register server node' });
    await user.type(within(dialog).getByLabelText(/node name/i), 'nib-cards-srv01');
    await user.type(within(dialog).getByLabelText(/display name/i), 'Cards');
    await user.type(within(dialog).getByLabelText(/ip address or hostname/i), '10.10.50.5');
    await user.selectOptions(within(dialog).getByLabelText(/^log format/i), 'STRUCTURED_TEXT');
    await user.click(within(dialog).getByRole('button', { name: 'Register server' }));
    await waitFor(() => expect(serversApi.createServer).toHaveBeenCalled());
    expect(telemetry.value.loadServers).toHaveBeenCalled();
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Register server node' })).toBeNull());
  });

  it('editing opens the prefilled dialog from the card menu', async () => {
    const user = userEvent.setup();
    render(PERSONAS.admin);
    await user.click(screen.getByRole('button', { name: 'Manage nib-wso2-esb01' }));
    await user.click(screen.getByRole('menuitem', { name: 'Edit server' }));
    const dialog = screen.getByRole('dialog', { name: 'Edit nib-wso2-esb01' });
    expect(within(dialog).getByLabelText(/node name/i)).toHaveValue('nib-wso2-esb01');
  });

  it('deleting the selected node resets the log filter to all servers', async () => {
    serversApi.deleteServer.mockResolvedValue({ status: 204 });
    const user = userEvent.setup();
    render(PERSONAS.admin);
    await user.click(within(screen.getByRole('article', { name: 'nib-wso2-esb01' })).getByRole('button', { pressed: false }));
    await waitFor(() => expect(screen.getByTestId('log-viewer')).toHaveAttribute('data-server', 'nib-wso2-esb01'));

    await user.click(screen.getByRole('button', { name: 'Manage nib-wso2-esb01' }));
    await user.click(screen.getByRole('menuitem', { name: 'Delete server' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete nib-wso2-esb01' });
    await user.type(within(dialog).getByLabelText(/type the node name to confirm/i), 'nib-wso2-esb01');
    await user.click(within(dialog).getByRole('button', { name: 'Delete server' }));

    await waitFor(() => expect(serversApi.deleteServer).toHaveBeenCalledWith('nib-wso2-esb01'));
    await waitFor(() => expect(screen.getByTestId('log-viewer')).toHaveAttribute('data-server', 'ALL'));
    expect(telemetry.value.loadServers).toHaveBeenCalled();
  });
});

describe('ServersPage — ingestion jobs (Phase 3)', () => {
  const queuedJob = {
    id: 31, source: 'UPLOAD', fileName: 'wso2.log', serverName: 'nib-wso2-esb01', status: 'QUEUED', progressPercent: 0,
    ingestedCount: 0, skippedCount: 0, totalBytes: 100, createdBy: 'emeliya', finishedAt: null,
  };

  it('operators see the recent ingestion jobs card', async () => {
    render();
    expect(await screen.findByRole('heading', { name: 'Recent ingestion jobs' })).toBeInTheDocument();
    expect(await screen.findByText('No ingestion jobs yet')).toBeInTheDocument();
    expect(ingestionApi.listJobs).toHaveBeenCalledWith({ page: 0, size: 10 });
  });

  it.each([
    ['support', PERSONAS.support],
    ['auditor', PERSONAS.auditor],
  ])('%s (no SERVERS_MANAGE) does not see the jobs card', async (_n, persona) => {
    render(persona);
    await waitFor(() => expect(logsApi.getLogs).toHaveBeenCalled());
    expect(screen.queryByRole('heading', { name: 'Recent ingestion jobs' })).not.toBeInTheDocument();
    expect(ingestionApi.listJobs).not.toHaveBeenCalled();
  });

  it('a card upload that is queued (202) reloads the jobs card and shows the job', async () => {
    logsApi.uploadLogFile.mockResolvedValue({ status: 202, data: { jobId: 31, status: 'QUEUED', serverName: 'nib-wso2-esb01', fileName: 'wso2.log' } });
    const user = userEvent.setup();
    const { container } = render();
    await waitFor(() => expect(ingestionApi.listJobs).toHaveBeenCalledTimes(1));

    ingestionApi.listJobs.mockResolvedValue({ data: { jobs: [queuedJob], currentPage: 0, totalItems: 1, totalPages: 1 } });
    await user.click(screen.getByTitle('Upload log file directly to nib-wso2-esb01'));
    await user.upload(container.querySelector('input[type="file"][class~="hidden"], input[type="file"]'), new File(['x'], 'wso2.log', { type: 'text/plain' }));

    await waitFor(() => expect(logsApi.uploadLogFile).toHaveBeenCalledWith(expect.any(File), 'nib-wso2-esb01'));
    expect(await screen.findByText(/wso2\.log queued for ingestion \(job #31\)/)).toBeInTheDocument();
    await waitFor(() => expect(ingestionApi.listJobs).toHaveBeenCalledTimes(2));
    expect(await screen.findByText('Queued')).toBeInTheDocument();
    expect(telemetry.value.refreshAll).not.toHaveBeenCalled();
  });
});
