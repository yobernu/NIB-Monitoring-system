import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import IngestionPage from './IngestionPage';
import { ingestionApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

const telemetry = vi.hoisted(() => ({ value: null }));

vi.mock('../state/TelemetryProvider', () => ({
  useTelemetry: () => telemetry.value,
  useVisiblePolling: () => {},
}));
vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  ingestionApi: { listJobs: vi.fn(), getJob: vi.fn(), retryJob: vi.fn(), getStatus: vi.fn() },
}));

const status = {
  watcher: { lastScanAt: new Date().toISOString(), problem: null, unstableFiles: 0, stuckFiles: 0 },
  workers: { total: 3, busy: 1, available: true },
  disks: [{ name: 'incoming', freeBytes: 50 * 1024 ** 3, low: false }, { name: 'upload spool', freeBytes: 50 * 1024 ** 3, low: false }],
  nodes: [
    { name: 'nib-superapp-srv01', waitingFiles: 2, waitingBytes: 2048, queued: 1, running: 1, retrying: 0, completed24h: 12, failed24h: 0, rejected24h: 0,
      duplicates24h: 1, lastFileReceivedAt: new Date().toISOString(), expectedIntervalMinutes: 60, silent: false, stuckFiles: 0 },
    { name: 'nib-t24-core01', waitingFiles: 0, waitingBytes: 0, queued: 0, running: 0, retrying: 0, completed24h: 0, failed24h: 1, rejected24h: 2,
      duplicates24h: 0, lastFileReceivedAt: null, expectedIntervalMinutes: 30, silent: true, stuckFiles: 0 },
  ],
  unrouted: { waitingFiles: 0, rejected24h: 3 },
};

const failedJob = {
  id: 41, source: 'WATCHER', fileName: 'core.log', serverName: 'nib-t24-core01', status: 'FAILED', reasonCode: 'DATABASE_UNAVAILABLE',
  errorMessage: 'The database was unavailable for 8 attempts.', ingestedCount: 120, filteredCount: 3, skippedCount: 1, redactedCount: 2,
  futureDatedCount: 0, historicalErrorCount: 5, totalBytes: 4096, processedBytes: 2048, linesRead: 130, attempts: 8, retryable: true,
  nodeChoiceRequired: false, createdAt: '2026-11-25T08:00:00', sourcePath: 'nib-t24-core01/core.log',
};
const unroutedJob = {
  id: 42, source: 'WATCHER', fileName: 'gateway.log', serverName: null, status: 'REJECTED', reasonCode: 'UNKNOWN_NODE',
  errorMessage: "No node's file-name patterns match this file.", ingestedCount: 0, filteredCount: 0, skippedCount: 0,
  retryable: true, nodeChoiceRequired: true, createdAt: '2026-11-25T08:05:00',
};
const continued = {
  id: 43, source: 'WATCHER', fileName: 'wso2carbon.log.1', serverName: 'nib-wso2-esb01', status: 'COMPLETED', ingestedCount: 1,
  extendsJobId: 40, startOffset: 1024, retryable: false, createdAt: '2026-11-25T08:10:00',
};

const listResponse = (jobs) => ({ data: { jobs, currentPage: 0, totalItems: jobs.length, totalPages: 1 } });

const render = () => renderWithProviders(<MemoryRouter><IngestionPage /></MemoryRouter>, { user: PERSONAS.operator });

beforeEach(() => {
  telemetry.value = { servers: [{ name: 'nib-superapp-srv01' }, { name: 'nib-t24-core01' }, { name: 'nib-wso2-esb01' }], refreshAll: vi.fn() };
  ingestionApi.getStatus.mockReset().mockResolvedValue({ data: status });
  ingestionApi.listJobs.mockReset().mockResolvedValue(listResponse([failedJob, unroutedJob, continued]));
  ingestionApi.getJob.mockReset();
  ingestionApi.retryJob.mockReset();
});

describe('IngestionPage', () => {
  it('shows the watcher, workers, disks and every node with its backlog and problems', async () => {
    render();
    const table = await screen.findByRole('table', { name: 'Deliveries per node' });
    expect(screen.getByText('1 / 3 busy')).toBeInTheDocument();
    const t24 = within(table).getByText('nib-t24-core01').closest('tr');
    expect(within(t24).getByText('Silent')).toBeInTheDocument();
    expect(within(t24).getByText('1 / 2')).toBeInTheDocument();
    expect(screen.getByText('1 node(s) need attention')).toBeInTheDocument();
  });

  it('lists jobs with readable reasons and continued deliveries', async () => {
    render();
    const jobs = await screen.findByRole('table', { name: 'Ingestion jobs' });
    expect(within(jobs).getByText('Database unavailable')).toBeInTheDocument();
    expect(within(jobs).getByText('No node could be determined for the file')).toBeInTheDocument();
    expect(within(jobs).getByText('no node')).toBeInTheDocument();
    expect(within(jobs).getAllByRole('button', { name: /retry/i })).toHaveLength(2);
  });

  it('filters by status preset and by node (clicking a node row)', async () => {
    const user = userEvent.setup();
    render();
    await screen.findByRole('table', { name: 'Ingestion jobs' });
    await user.selectOptions(screen.getByLabelText('Status'), 'FAILED,REJECTED');
    await waitFor(() => expect(ingestionApi.listJobs).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'FAILED,REJECTED', page: 0 })));
    await user.click(screen.getByRole('row', { name: 'Show ingestion jobs of nib-t24-core01' }));
    await waitFor(() => expect(ingestionApi.listJobs).toHaveBeenLastCalledWith({ page: 0, size: 20, serverName: 'nib-t24-core01' }));
  });

  it('retrying an unattributed file requires choosing the node', async () => {
    ingestionApi.retryJob.mockResolvedValue({ data: { ...unroutedJob, id: 44, status: 'QUEUED', serverName: 'nib-superapp-srv01' } });
    const user = userEvent.setup();
    render();
    const jobs = await screen.findByRole('table', { name: 'Ingestion jobs' });
    const row = within(jobs).getByText('gateway.log').closest('tr');
    await user.click(within(row).getByRole('button', { name: /retry/i }));
    const dialog = screen.getByRole('dialog', { name: 'Retry job #42' });
    await user.click(within(dialog).getByRole('button', { name: 'Retry' }));
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Choose the node');
    expect(ingestionApi.retryJob).not.toHaveBeenCalled();
    await user.selectOptions(within(dialog).getByLabelText(/^node/i), 'nib-superapp-srv01');
    await user.click(within(dialog).getByRole('button', { name: 'Retry' }));
    await waitFor(() => expect(ingestionApi.retryJob).toHaveBeenCalledWith(42, 'nib-superapp-srv01'));
    expect(await screen.findByText('Job #42 retried as job #44.')).toBeInTheDocument();
    await waitFor(() => expect(telemetry.value.refreshAll).toHaveBeenCalled());
  });

  it('a refused retry shows the server reason and keeps the dialog open', async () => {
    ingestionApi.retryJob.mockRejectedValue({ response: { status: 409, data: { code: 'JOB_SUPERSEDED', message: 'A later job already retried or continued this file.' } } });
    const user = userEvent.setup();
    render();
    const jobs = await screen.findByRole('table', { name: 'Ingestion jobs' });
    await user.click(within(within(jobs).getByText('core.log').closest('tr')).getByRole('button', { name: /retry/i }));
    const dialog = screen.getByRole('dialog', { name: 'Retry job #41' });
    expect(within(dialog).queryByLabelText(/^node/i)).toBeNull();
    await user.click(within(dialog).getByRole('button', { name: 'Retry' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('A later job already retried');
    expect(ingestionApi.retryJob).toHaveBeenCalledWith(41, undefined);
  });

  it('the detail sheet explains the counters and links related jobs', async () => {
    ingestionApi.getJob.mockResolvedValue({ data: { ...continued, id: 40, fileName: 'wso2carbon.log', extendsJobId: null, startOffset: 0 } });
    const user = userEvent.setup();
    render();
    const jobs = await screen.findByRole('table', { name: 'Ingestion jobs' });
    await user.click(within(jobs).getByRole('row', { name: /Details of job 41/ }));
    let sheet = screen.getByRole('dialog', { name: 'Ingestion job #41' });
    expect(within(sheet).getByText('The database was unavailable for 8 attempts.')).toBeInTheDocument();
    expect(within(sheet).getByText('Secrets removed from')).toBeInTheDocument();
    expect(within(sheet).getByText('nib-t24-core01/core.log')).toBeInTheDocument();
    await user.keyboard('{Escape}');

    await user.click(within(jobs).getByRole('row', { name: /Details of job 43/ }));
    sheet = screen.getByRole('dialog', { name: 'Ingestion job #43' });
    expect(within(sheet).getByText('1.0 KB already stored')).toBeInTheDocument();
    await user.click(within(sheet).getByRole('button', { name: '#40' }));
    expect(await screen.findByRole('dialog', { name: 'Ingestion job #40' })).toBeInTheDocument();
    expect(ingestionApi.getJob).toHaveBeenCalledWith(40);
  });

  it('a failing status or job list is reported, not shown as empty', async () => {
    ingestionApi.getStatus.mockRejectedValue({ response: { status: 500, data: { message: 'status down' } } });
    ingestionApi.listJobs.mockRejectedValue({ response: { status: 500, data: { message: 'jobs down' } } });
    render();
    expect(await screen.findByText('Ingestion status unavailable')).toBeInTheDocument();
    expect(await screen.findByText('Ingestion jobs could not be loaded')).toBeInTheDocument();
    expect(screen.queryByText('No ingestion jobs match')).toBeNull();
  });
});
