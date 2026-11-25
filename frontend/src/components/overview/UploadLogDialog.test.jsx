import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { act, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import UploadLogDialog from './UploadLogDialog';
import { logsApi, ingestionApi } from '../../api/client';
import { renderWithProviders, PERSONAS } from '../../test/utils';

vi.mock('../../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  logsApi: { uploadLogFile: vi.fn() },
  ingestionApi: { getJob: vi.fn(), listJobs: vi.fn() },
}));

const SERVERS = [{ name: 'nib-superapp-srv01' }, { name: 'nib-t24-core01' }];
const ACCEPTED = { jobId: 7, status: 'QUEUED', serverName: 'nib-t24-core01', fileName: 't24.log', message: 'Queued as job 7' };

const job = (over = {}) => ({
  id: 7, source: 'UPLOAD', fileName: 't24.log', serverName: 'nib-t24-core01', status: 'RUNNING',
  totalBytes: 4096, processedBytes: 2048, progressPercent: 40, linesRead: 10, ingestedCount: 8, skippedCount: 2,
  errorMessage: null, createdBy: 'emeliya', createdAt: '2026-11-07T10:00:00', startedAt: '2026-11-07T10:00:01',
  finishedAt: null, durationMs: null, ...over,
});

/** Advances the (fake) clock so the 1 s job poll fires, and lets its promise settle. */
const tick = (ms = 1000) => act(() => vi.advanceTimersByTimeAsync(ms));

function setup(props = {}) {
  const handlers = { onClose: vi.fn(), onUploaded: vi.fn(), onQueued: vi.fn() };
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  const view = renderWithProviders(<UploadLogDialog servers={SERVERS} {...handlers} {...props} />, { user: PERSONAS.operator });
  return { user, view, ...handlers };
}

async function submitFile(user, name = 't24.log') {
  await user.selectOptions(screen.getByLabelText(/target node for log upload/i), 'nib-t24-core01');
  await user.upload(screen.getByLabelText(/^log file/i), new File(['2026-10-01 10:00:00 [INFO] nib-t24-core01 ok'], name, { type: 'text/plain' }));
  await user.click(screen.getByRole('button', { name: 'Upload' }));
}

const progress = () => screen.getByRole('progressbar', { name: 'Upload ingestion progress' });

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  logsApi.uploadLogFile.mockReset();
  ingestionApi.getJob.mockReset();
});

afterEach(() => {
  vi.useRealTimers();
});

describe('UploadLogDialog — asynchronous ingestion', () => {
  it('202 → shows the queued job, follows its progress and reports completion', async () => {
    logsApi.uploadLogFile.mockResolvedValue({ status: 202, data: ACCEPTED });
    ingestionApi.getJob
      .mockResolvedValueOnce({ data: job({ status: 'RUNNING', progressPercent: 40 }) })
      .mockResolvedValueOnce({ data: job({ status: 'COMPLETED', progressPercent: 100, ingestedCount: 1250, filteredCount: 40, skippedCount: 3, finishedAt: '2026-11-07T10:00:09', durationMs: 8000 }) });
    const { user, onUploaded, onQueued, onClose } = setup();

    await submitFile(user);
    expect(logsApi.uploadLogFile).toHaveBeenCalledWith(expect.any(File), 'nib-t24-core01');
    expect(onQueued).toHaveBeenCalledWith(ACCEPTED);

    // Queued state straight from the 202 response (no poll yet)
    expect(await screen.findByText('Queued')).toBeInTheDocument();
    expect(screen.getByText(/job #7/)).toBeInTheDocument();
    expect(progress()).toHaveAttribute('aria-valuenow', '0');

    await tick();
    expect(ingestionApi.getJob).toHaveBeenCalledWith(7);
    await waitFor(() => expect(progress()).toHaveAttribute('aria-valuenow', '40'));
    expect(screen.getByText('Running')).toBeInTheDocument();
    expect(screen.getByText(/ingestion continues on the server/i)).toBeInTheDocument();
    expect(onUploaded).not.toHaveBeenCalled();

    await tick();
    await waitFor(() => expect(screen.getByText('Ingestion complete')).toBeInTheDocument());
    expect(progress()).toHaveAttribute('aria-valuenow', '100');
    expect(screen.getByText('1,250 log entries saved, 40 noise entries filtered, 3 entries could not be parsed.')).toBeInTheDocument();
    expect(screen.getByText('Filtered').nextElementSibling).toHaveTextContent('40');
    expect(screen.getByText('8 s')).toBeInTheDocument();
    expect(onUploaded).toHaveBeenCalledWith(expect.objectContaining({ id: 7, status: 'COMPLETED' }));
    expect(await screen.findByText('t24.log: ingested 1,250 log entries into nib-t24-core01.')).toBeInTheDocument();

    // Terminal: polling stops
    await tick(5000);
    expect(ingestionApi.getJob).toHaveBeenCalledTimes(2);

    await user.click(screen.getByRole('button', { name: 'Done' }));
    expect(onClose).toHaveBeenCalled();
  });

  it('a FAILED job shows the server reason and does not refresh telemetry', async () => {
    logsApi.uploadLogFile.mockResolvedValue({ status: 202, data: ACCEPTED });
    ingestionApi.getJob.mockResolvedValue({ data: job({ status: 'FAILED', errorMessage: 'File is not valid UTF-8 text', finishedAt: '2026-11-07T10:00:02' }) });
    const { user, onUploaded } = setup();

    await submitFile(user);
    await tick();
    expect(await screen.findByText('Ingestion failed')).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('File is not valid UTF-8 text');
    expect(await screen.findByText('Ingestion of t24.log failed.')).toBeInTheDocument();
    expect(onUploaded).not.toHaveBeenCalled();

    // "Upload another" returns to the form
    await user.click(screen.getByRole('button', { name: 'Upload another' }));
    expect(screen.getByLabelText(/^log file/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Upload' })).toBeDisabled();
  });

  it('409 DUPLICATE_FILE explains that the file was already ingested and keeps the form', async () => {
    logsApi.uploadLogFile.mockRejectedValue({
      response: { status: 409, data: { status: 409, code: 'DUPLICATE_FILE', error: 'Conflict', message: 'This file was already ingested by job #12 on 2026-11-06 22:10.' } },
    });
    const { user, onQueued } = setup();
    await submitFile(user);

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('This file was already ingested');
    expect(alert).toHaveTextContent('job #12 on 2026-11-06 22:10');
    expect(screen.getByRole('button', { name: 'Upload' })).toBeEnabled();
    expect(onQueued).not.toHaveBeenCalled();
    expect(ingestionApi.getJob).not.toHaveBeenCalled();
  });

  it('503 INGESTION_QUEUE_FULL asks to retry later', async () => {
    logsApi.uploadLogFile.mockRejectedValue({
      response: { status: 503, data: { status: 503, code: 'INGESTION_QUEUE_FULL', error: 'Service Unavailable', message: 'The ingestion queue is full. Try again later.' } },
    });
    const { user } = setup();
    await submitFile(user);
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('The ingestion queue is full');
    expect(alert).toHaveTextContent('Try again later.');
  });

  it('other upload errors keep the toast message', async () => {
    logsApi.uploadLogFile.mockRejectedValue({ response: { status: 400, data: { code: 'BAD_REQUEST', message: 'Only .log and .txt files can be uploaded' } } });
    const { user } = setup();
    await submitFile(user, 'x.log');
    expect(await screen.findByText('Upload failed: Only .log and .txt files can be uploaded')).toBeInTheDocument();
    expect(screen.getByRole('dialog', { name: 'Upload log file' })).toBeInTheDocument();
  });

  it('closing while the job runs keeps it running server-side and stops polling (unmount)', async () => {
    logsApi.uploadLogFile.mockResolvedValue({ status: 202, data: ACCEPTED });
    ingestionApi.getJob.mockResolvedValue({ data: job({ status: 'RUNNING', progressPercent: 10 }) });
    const { user, view, onClose } = setup();

    await submitFile(user);
    await tick();
    await waitFor(() => expect(progress()).toHaveAttribute('aria-valuenow', '10'));
    expect(ingestionApi.getJob).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('button', { name: 'Close' }));
    expect(onClose).toHaveBeenCalled();
    expect(await screen.findByText(/t24\.log is still being ingested/)).toBeInTheDocument();

    view.unmount();
    await tick(5000);
    expect(ingestionApi.getJob).toHaveBeenCalledTimes(1);
  });

  it('the dialog cannot be dismissed while the file is being sent', async () => {
    let resolve;
    logsApi.uploadLogFile.mockReturnValue(new Promise((r) => { resolve = r; }));
    const { user, onClose } = setup();
    await submitFile(user);
    await user.keyboard('{Escape}');
    expect(onClose).not.toHaveBeenCalled();
    await act(async () => resolve({ status: 202, data: ACCEPTED }));
    expect(await screen.findByText('Queued')).toBeInTheDocument();
  });
});
