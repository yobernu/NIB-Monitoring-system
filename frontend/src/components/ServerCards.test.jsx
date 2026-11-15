import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ServerCards from './ServerCards';
import { logsApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  logsApi: { uploadLogFile: vi.fn() },
}));

// Upload + status override require SERVERS_MANAGE (operator persona)
const render = (ui, persona = PERSONAS.operator) => renderWithProviders(ui, { user: persona });

const servers = [
  { name: 'nib-superapp-srv01', displayName: 'Nib SuperApp API Gateway', ipAddress: '10.10.10.21', status: 'ONLINE', logFormat: 'PIPE_DELIMITED', totalLogCount: 1200, errorLogCount: 3 },
  { name: 'nib-wso2-esb01', displayName: 'Nib WSO2 ESB', ipAddress: '10.10.20.15', status: 'DEGRADED', logFormat: 'XML_BRACKETED', totalLogCount: 800, errorLogCount: 40 },
  { name: 'nib-t24-core01', displayName: 'Nib T24 Core', ipAddress: '10.10.30.50', status: 'OFFLINE', logFormat: 'STRUCTURED_TEXT', totalLogCount: 0, errorLogCount: 0 },
];

const cardOf = (name) => screen.getByRole('article', { name });

beforeEach(() => { logsApi.uploadLogFile.mockReset(); });

describe('ServerCards (FR-7.1 / FR-1.2 upload)', () => {
  it('renders one card per node with status, address, format, volume and error rate', () => {
    render(<ServerCards servers={servers} onUpdateStatus={vi.fn()} />);
    expect(screen.getAllByTestId('server-card')).toHaveLength(3);
    const wso2 = cardOf('nib-wso2-esb01');
    expect(within(wso2).getByText('DEGRADED')).toBeInTheDocument();
    expect(within(wso2).getByText('10.10.20.15')).toBeInTheDocument();
    expect(within(wso2).getByText('XML_BRACKETED')).toBeInTheDocument();
    expect(within(wso2).getByText('800')).toBeInTheDocument();
    expect(within(wso2).getByText('5.0%')).toBeInTheDocument();
    expect(within(wso2).getByRole('meter', { name: /error rate/i })).toHaveAttribute('aria-valuenow', '5');
    expect(within(cardOf('nib-superapp-srv01')).getByText('ONLINE')).toBeInTheDocument();
    expect(within(cardOf('nib-t24-core01')).getByText('OFFLINE')).toBeInTheDocument();
    expect(within(cardOf('nib-t24-core01')).getByText('0.0%')).toBeInTheDocument();
  });

  it('tolerates an empty / invalid server list', () => {
    expect(() => render(<ServerCards servers={null} onUpdateStatus={vi.fn()} />)).not.toThrow();
    expect(screen.getByText('No server nodes')).toBeInTheDocument();
  });

  it('never renders NaN for nodes without counters', () => {
    const { container } = render(<ServerCards servers={[{ name: 'x-node', status: 'ONLINE' }, null]} onUpdateStatus={vi.fn()} />);
    expect(container.textContent).not.toMatch(/NaN|undefined/);
  });

  it('selecting a card reports the node and exposes aria-pressed; selecting again clears it', async () => {
    const onSelectServer = vi.fn();
    const user = userEvent.setup();
    const { rerender } = render(<ServerCards servers={servers} onSelectServer={onSelectServer} onUpdateStatus={vi.fn()} />);
    await user.click(within(cardOf('nib-wso2-esb01')).getByRole('button', { pressed: false, name: /nib-wso2-esb01/ }));
    expect(onSelectServer).toHaveBeenCalledWith('nib-wso2-esb01');

    rerender(<ServerCards servers={servers} selectedServer="nib-wso2-esb01" onSelectServer={onSelectServer} onUpdateStatus={vi.fn()} />);
    await user.click(within(cardOf('nib-wso2-esb01')).getByRole('button', { pressed: true }));
    expect(onSelectServer).toHaveBeenLastCalledWith(null);
  });

  it('uploads the chosen file to the card\'s server and reports the result', async () => {
    logsApi.uploadLogFile.mockResolvedValue({ data: { message: 'Successfully parsed & ingested 42 log entries for server nib-wso2-esb01', logCount: 42 } });
    const onLogUploaded = vi.fn();
    const user = userEvent.setup();
    const { container } = render(<ServerCards servers={servers} onUpdateStatus={vi.fn()} onLogUploaded={onLogUploaded} />);

    await user.click(screen.getByTitle('Upload log file directly to nib-wso2-esb01'));
    const file = new File(['[2026-10-01] [INFO] [nib-wso2-esb01] [Svc] ok'], 'wso2carbon.log', { type: 'text/plain' });
    await user.upload(container.querySelector('input[type="file"]'), file);

    await waitFor(() => expect(logsApi.uploadLogFile).toHaveBeenCalledWith(file, 'nib-wso2-esb01'));
    expect(await screen.findByText(/ingested 42 log entries/)).toBeInTheDocument();
    expect(onLogUploaded).toHaveBeenCalled();
  });

  it('file picker only offers .log / .txt files', () => {
    const { container } = render(<ServerCards servers={servers} onUpdateStatus={vi.fn()} />);
    expect(container.querySelector('input[type="file"]')).toHaveAttribute('accept', '.log,.txt');
  });

  it('a file selected without choosing a server card is not uploaded', async () => {
    const user = userEvent.setup();
    const { container } = render(<ServerCards servers={servers} onUpdateStatus={vi.fn()} />);
    await user.upload(container.querySelector('input[type="file"]'), new File(['x'], 'x.log'));
    expect(logsApi.uploadLogFile).not.toHaveBeenCalled();
  });

  it('upload failure shows the backend error', async () => {
    logsApi.uploadLogFile.mockImplementation(async () => {
      throw { message: 'Request failed', response: { data: { error: 'Uploaded file is empty or missing' } } };
    });
    const onLogUploaded = vi.fn();
    const user = userEvent.setup();
    const { container } = render(<ServerCards servers={servers} onUpdateStatus={vi.fn()} onLogUploaded={onLogUploaded} />);
    await user.click(screen.getByTitle('Upload log file directly to nib-superapp-srv01'));
    await user.upload(container.querySelector('input[type="file"]'), new File([''], 'empty.log'));
    expect(await screen.findByText('Upload failed: Uploaded file is empty or missing')).toBeInTheDocument();
    expect(onLogUploaded).not.toHaveBeenCalled();
  });

  it.each([
    ['auditor', PERSONAS.auditor],
    ['support', PERSONAS.support],
  ])('%s (no SERVERS_MANAGE) gets no upload buttons and no status override', (_n, persona) => {
    render(<ServerCards servers={servers} onUpdateStatus={vi.fn()} />, persona);
    expect(screen.queryAllByTitle(/upload log file directly/i)).toHaveLength(0);
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument();
    expect(within(cardOf('nib-wso2-esb01')).getByText('DEGRADED')).toBeInTheDocument();
  });

  it('status override select calls onUpdateStatus', async () => {
    const onUpdateStatus = vi.fn();
    const user = userEvent.setup();
    render(<ServerCards servers={servers} onUpdateStatus={onUpdateStatus} />);
    const select = within(cardOf('nib-superapp-srv01')).getByRole('combobox', { name: 'Set status of nib-superapp-srv01' });
    expect(select).toHaveValue('ONLINE');
    await user.selectOptions(select, 'DEGRADED');
    expect(onUpdateStatus).toHaveBeenCalledWith('nib-superapp-srv01', 'DEGRADED');
  });
});

describe('ServerCards — node administration (ROLE_ADMIN) and metrics', () => {
  const withMetrics = [
    { ...servers[0], cpuPercent: 35, memoryPercent: 72, diskPercent: 95, metricsUpdatedAt: new Date().toISOString() },
    servers[1],
  ];

  it('admins get a "Manage {name}" menu with Edit and Delete', async () => {
    const onEdit = vi.fn();
    const onDelete = vi.fn();
    const user = userEvent.setup();
    render(<ServerCards servers={withMetrics} onUpdateStatus={vi.fn()} onEdit={onEdit} onDelete={onDelete} />, PERSONAS.admin);

    await user.click(within(cardOf('nib-wso2-esb01')).getByRole('button', { name: 'Manage nib-wso2-esb01' }));
    await user.click(screen.getByRole('menuitem', { name: 'Edit server' }));
    expect(onEdit).toHaveBeenCalledWith(expect.objectContaining({ name: 'nib-wso2-esb01' }));

    await user.click(within(cardOf('nib-superapp-srv01')).getByRole('button', { name: 'Manage nib-superapp-srv01' }));
    await user.click(screen.getByRole('menuitem', { name: 'Delete server' }));
    expect(onDelete).toHaveBeenCalledWith(expect.objectContaining({ name: 'nib-superapp-srv01' }));
  });

  it('operators (SERVERS_MANAGE without ROLE_ADMIN) keep upload/status but get no manage menu', () => {
    render(<ServerCards servers={withMetrics} onUpdateStatus={vi.fn()} onEdit={vi.fn()} onDelete={vi.fn()} />, PERSONAS.operator);
    expect(screen.queryByRole('button', { name: /^manage /i })).toBeNull();
    expect(screen.getByRole('button', { name: 'Upload log file directly to nib-superapp-srv01' })).toBeInTheDocument();
  });

  it('read-only roles see neither management nor upload controls', () => {
    render(<ServerCards servers={withMetrics} onUpdateStatus={vi.fn()} onEdit={vi.fn()} onDelete={vi.fn()} />, PERSONAS.support);
    expect(screen.queryByRole('button', { name: /^manage /i })).toBeNull();
    expect(screen.queryByRole('button', { name: /upload log file/i })).toBeNull();
  });

  it('shows CPU / memory / disk bars with threshold tones, or "No metrics yet"', () => {
    render(<ServerCards servers={withMetrics} onUpdateStatus={vi.fn()} />, PERSONAS.support);
    const srv = cardOf('nib-superapp-srv01');
    expect(within(srv).getByRole('meter', { name: 'nib-superapp-srv01 cpu utilisation' })).toHaveAttribute('aria-valuetext', '35% (normal)');
    expect(within(srv).getByRole('meter', { name: 'nib-superapp-srv01 memory utilisation' })).toHaveAttribute('aria-valuetext', '72% (high)');
    expect(within(srv).getByRole('meter', { name: 'nib-superapp-srv01 disk utilisation' })).toHaveAttribute('aria-valuetext', '95% (critical)');
    expect(within(cardOf('nib-wso2-esb01')).getByText('No metrics yet')).toBeInTheDocument();
  });
});

describe('ServerCards — asynchronous upload (Phase 3)', () => {
  async function uploadTo(server, name = 'nightly.log') {
    const onLogUploaded = vi.fn();
    const user = userEvent.setup();
    const { container } = render(<ServerCards servers={servers} onUpdateStatus={vi.fn()} onLogUploaded={onLogUploaded} />);
    await user.click(screen.getByTitle(`Upload log file directly to ${server}`));
    await user.upload(container.querySelector('input[type="file"]'), new File(['x'], name, { type: 'text/plain' }));
    return { onLogUploaded };
  }

  it('202: reports the queued job and hands the job reference to the page', async () => {
    const accepted = { jobId: 9, status: 'QUEUED', serverName: 'nib-t24-core01', fileName: 'nightly.log', message: 'Queued' };
    logsApi.uploadLogFile.mockResolvedValue({ status: 202, data: accepted });
    const { onLogUploaded } = await uploadTo('nib-t24-core01');
    expect(await screen.findByText('nib-t24-core01: nightly.log queued for ingestion (job #9).')).toBeInTheDocument();
    expect(onLogUploaded).toHaveBeenCalledWith(accepted);
  });

  it('409 DUPLICATE_FILE says the file was already ingested', async () => {
    logsApi.uploadLogFile.mockRejectedValue({ response: { status: 409, data: { code: 'DUPLICATE_FILE', message: 'Already ingested by job #4.' } } });
    const { onLogUploaded } = await uploadTo('nib-superapp-srv01');
    expect(await screen.findByText('nightly.log was already ingested: Already ingested by job #4.')).toBeInTheDocument();
    expect(onLogUploaded).not.toHaveBeenCalled();
  });

  it('503 INGESTION_QUEUE_FULL asks to retry later', async () => {
    logsApi.uploadLogFile.mockRejectedValue({ response: { status: 503, data: { code: 'INGESTION_QUEUE_FULL', message: 'Queue full' } } });
    await uploadTo('nib-superapp-srv01');
    expect(await screen.findByText('The ingestion queue is full — try again in a few minutes.')).toBeInTheDocument();
  });
});
