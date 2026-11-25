import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import IngestionJobsCard, { JOBS_POLL_INTERVAL_MS } from './IngestionJobsCard';
import { ingestionApi } from '../../api/client';
import { renderWithProviders, PERSONAS } from '../../test/utils';
import { formatBytes, formatDuration, jobPercent, isActiveJob } from './jobModel';

vi.mock('../../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  ingestionApi: { getJob: vi.fn(), listJobs: vi.fn() },
}));

const job = (over = {}) => ({
  id: 1, source: 'UPLOAD', fileName: 'superapp.log', serverName: 'nib-superapp-srv01', status: 'COMPLETED',
  totalBytes: 2 * 1024 * 1024, processedBytes: 2 * 1024 * 1024, progressPercent: 100, linesRead: 1500,
  ingestedCount: 1480, skippedCount: 20, errorMessage: null, createdBy: 'emeliya', createdAt: '2026-11-07T09:00:00',
  startedAt: '2026-11-07T09:00:01', finishedAt: '2026-11-07T09:00:30', durationMs: 29000, ...over,
});

const page = (jobs) => ({ data: { jobs, currentPage: 0, totalItems: jobs.length, totalPages: 1 } });
const tick = (ms = JOBS_POLL_INTERVAL_MS) => act(() => vi.advanceTimersByTimeAsync(ms));

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  ingestionApi.listJobs.mockReset();
});

afterEach(() => {
  vi.useRealTimers();
});

describe('IngestionJobsCard', () => {
  it('lists the latest jobs with file, node, source, status, counts and failure reason', async () => {
    ingestionApi.listJobs.mockResolvedValue(page([
      job({ id: 3, source: 'WATCHER', fileName: 'wso2carbon.log', serverName: 'nib-wso2-esb01', status: 'FAILED', errorMessage: 'Unreadable file', ingestedCount: 0, skippedCount: 0, createdBy: null }),
      job(),
    ]));
    renderWithProviders(<MemoryRouter><IngestionJobsCard /></MemoryRouter>, { user: PERSONAS.operator });

    expect(await screen.findByText('wso2carbon.log')).toBeInTheDocument();
    expect(ingestionApi.listJobs).toHaveBeenCalledWith({ page: 0, size: 10 });
    const table = screen.getByRole('table', { name: 'Recent ingestion jobs' });
    const rows = within(table).getAllByRole('row').slice(1);
    expect(rows).toHaveLength(2);
    expect(within(rows[0]).getByText('Watcher')).toBeInTheDocument();
    expect(within(rows[0]).getByText('Failed')).toBeInTheDocument();
    expect(within(rows[0]).getByText('Unreadable file')).toBeInTheDocument();
    expect(within(rows[1]).getByText('Upload')).toBeInTheDocument();
    expect(within(rows[1]).getByText('Completed')).toBeInTheDocument();
    expect(within(rows[1]).getByText('nib-superapp-srv01')).toBeInTheDocument();
    expect(rows[1]).toHaveTextContent('1,480 / 20');
    expect(rows[1]).toHaveTextContent('2.0 MB');
  });

  it('shows an empty state and does not poll when nothing is active', async () => {
    ingestionApi.listJobs.mockResolvedValue(page([]));
    renderWithProviders(<MemoryRouter><IngestionJobsCard /></MemoryRouter>);
    expect(await screen.findByText('No ingestion jobs yet')).toBeInTheDocument();
    await tick(JOBS_POLL_INTERVAL_MS * 5);
    expect(ingestionApi.listJobs).toHaveBeenCalledTimes(1);
  });

  it('polls only while a job is queued or running, then reports the completion', async () => {
    const onJobFinished = vi.fn();
    ingestionApi.listJobs
      .mockResolvedValueOnce(page([job({ id: 9, status: 'QUEUED', progressPercent: 0, finishedAt: null })]))
      .mockResolvedValueOnce(page([job({ id: 9, status: 'RUNNING', progressPercent: 55, finishedAt: null })]))
      .mockResolvedValue(page([job({ id: 9, status: 'COMPLETED' })]));
    renderWithProviders(<MemoryRouter><IngestionJobsCard onJobFinished={onJobFinished} /></MemoryRouter>);

    expect(await screen.findByText('Queued')).toBeInTheDocument();
    expect(screen.getByText(/updating live/i)).toBeInTheDocument();

    await tick();
    await waitFor(() => expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '55'));

    await tick();
    await waitFor(() => expect(screen.getByText('Completed')).toBeInTheDocument());
    expect(onJobFinished).toHaveBeenCalledTimes(1);
    expect(onJobFinished).toHaveBeenCalledWith(expect.objectContaining({ id: 9, status: 'COMPLETED' }));

    const calls = ingestionApi.listJobs.mock.calls.length;
    await tick(JOBS_POLL_INTERVAL_MS * 5);
    expect(ingestionApi.listJobs).toHaveBeenCalledTimes(calls);
    expect(onJobFinished).toHaveBeenCalledTimes(1);
  });

  it('a tracked upload that already finished before the first load still triggers onJobFinished', async () => {
    const onJobFinished = vi.fn();
    ingestionApi.listJobs.mockResolvedValue(page([job({ id: 42, status: 'COMPLETED' }), job({ id: 41, status: 'COMPLETED' })]));
    renderWithProviders(<MemoryRouter><IngestionJobsCard refreshKey={1} trackJobId={42} onJobFinished={onJobFinished} /></MemoryRouter>);
    await waitFor(() => expect(onJobFinished).toHaveBeenCalledTimes(1));
    expect(onJobFinished).toHaveBeenCalledWith(expect.objectContaining({ id: 42 }));
  });

  it('reloads when refreshKey changes and on the refresh button', async () => {
    ingestionApi.listJobs.mockResolvedValue(page([job()]));
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const { rerender } = renderWithProviders(<MemoryRouter><IngestionJobsCard refreshKey={0} /></MemoryRouter>);
    await screen.findByText('superapp.log');
    expect(ingestionApi.listJobs).toHaveBeenCalledTimes(1);

    rerender(<MemoryRouter><IngestionJobsCard refreshKey={1} /></MemoryRouter>);
    await waitFor(() => expect(ingestionApi.listJobs).toHaveBeenCalledTimes(2));

    await user.click(screen.getByRole('button', { name: 'Refresh ingestion jobs' }));
    await waitFor(() => expect(ingestionApi.listJobs).toHaveBeenCalledTimes(3));
  });

  it('surfaces a load error', async () => {
    ingestionApi.listJobs.mockRejectedValue({ response: { status: 500, data: { message: 'Internal error' } } });
    renderWithProviders(<MemoryRouter><IngestionJobsCard /></MemoryRouter>);
    expect(await screen.findByRole('alert')).toHaveTextContent('Internal error');
  });
});

describe('job model helpers', () => {
  it('percent, activity and formatting', () => {
    expect(jobPercent({ status: 'COMPLETED', progressPercent: 12 })).toBe(100);
    expect(jobPercent({ status: 'RUNNING', progressPercent: 140 })).toBe(100);
    expect(jobPercent({ status: 'RUNNING', progressPercent: -3 })).toBe(0);
    expect(jobPercent({ status: 'RUNNING', progressPercent: 'x' })).toBe(0);
    expect(isActiveJob({ status: 'queued' })).toBe(true);
    expect(isActiveJob({ status: 'FAILED' })).toBe(false);
    expect(formatBytes(512)).toBe('512 B');
    expect(formatBytes(1536)).toBe('1.5 KB');
    expect(formatDuration(850)).toBe('850 ms');
    expect(formatDuration(12_400)).toBe('12 s');
    expect(formatDuration(185_000)).toBe('3 min 05 s');
    expect(formatDuration(null)).toBeNull();
  });
});
