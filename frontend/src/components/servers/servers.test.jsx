import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import NodeMetrics, { utilisationTone, formatRelativeTime } from './NodeMetrics';
import ServerFormModal, { isValidAddress } from './ServerFormModal';
import DeleteServerModal from './DeleteServerModal';
import { serversApi } from '../../api/client';
import { renderWithProviders } from '../../test/utils';

vi.mock('../../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  serversApi: { createServer: vi.fn(), updateServer: vi.fn(), deleteServer: vi.fn() },
}));

beforeEach(() => {
  serversApi.createServer.mockReset();
  serversApi.updateServer.mockReset();
  serversApi.deleteServer.mockReset();
});

const conflict = (message) => async () => {
  throw { response: { status: 409, data: { code: 'CONFLICT', message } } };
};

describe('NodeMetrics', () => {
  it('maps utilisation to tones at 70 % and 90 %', () => {
    expect(utilisationTone(10).label).toBe('normal');
    expect(utilisationTone(69.9).label).toBe('normal');
    expect(utilisationTone(70).label).toBe('high');
    expect(utilisationTone(89.9).label).toBe('high');
    expect(utilisationTone(90).label).toBe('critical');
  });

  it('renders accessible meters with values and tones, clamped to 0..100', () => {
    render(<NodeMetrics nodeName="nib-a" server={{ cpuPercent: 42, memoryPercent: 75.4, diskPercent: 120, metricsUpdatedAt: new Date().toISOString() }} />);
    const cpu = screen.getByRole('meter', { name: 'nib-a cpu utilisation' });
    expect(cpu).toHaveAttribute('aria-valuenow', '42');
    expect(cpu).toHaveAttribute('aria-valuetext', '42% (normal)');
    expect(screen.getByRole('meter', { name: 'nib-a memory utilisation' })).toHaveAttribute('aria-valuetext', '75% (high)');
    expect(screen.getByRole('meter', { name: 'nib-a disk utilisation' })).toHaveAttribute('aria-valuenow', '100');
    expect(screen.getByText('100%')).toBeInTheDocument();
    expect(screen.getByText(/metrics updated just now/i)).toBeInTheDocument();
  });

  it('shows "No metrics yet" when the node never reported', () => {
    render(<NodeMetrics nodeName="nib-a" server={{ cpuPercent: null }} />);
    expect(screen.getByText('No metrics yet')).toBeInTheDocument();
    expect(screen.queryByRole('meter')).toBeNull();
  });

  it('a partially reported node shows a dash for the missing metric', () => {
    render(<NodeMetrics nodeName="nib-a" server={{ cpuPercent: 5 }} />);
    expect(screen.getByRole('meter', { name: 'nib-a disk utilisation' })).toHaveAttribute('aria-valuetext', 'not reported');
  });

  it('formats relative times', () => {
    const now = Date.parse('2026-11-07T12:00:00Z');
    expect(formatRelativeTime('2026-11-07T11:55:00Z', now)).toBe('5 min ago');
    expect(formatRelativeTime('2026-11-07T09:00:00Z', now)).toBe('3 h ago');
    expect(formatRelativeTime('2026-11-05T12:00:00Z', now)).toBe('2 d ago');
    expect(formatRelativeTime(null, now)).toBeNull();
  });
});

describe('ServerFormModal — register', () => {
  const fill = async (user, overrides = {}) => {
    const v = { name: 'nib-cards-srv01', display: 'Nib Cards Gateway', ip: '10.10.50.5', ...overrides };
    if (v.name) await user.type(screen.getByLabelText(/node name/i), v.name);
    if (v.display) await user.type(screen.getByLabelText(/display name/i), v.display);
    if (v.ip) await user.type(screen.getByLabelText(/ip address or hostname/i), v.ip);
    await user.selectOptions(screen.getByLabelText(/^log format/i), v.format || 'PIPE_DELIMITED');
  };

  it('validates the node name and address client-side without calling the API', async () => {
    const user = userEvent.setup();
    renderWithProviders(<ServerFormModal onClose={vi.fn()} onSaved={vi.fn()} />);
    await fill(user, { name: 'Bad Name!', ip: '999.1.1.1' });
    await user.click(screen.getByRole('button', { name: 'Register server' }));
    expect(await screen.findByText(/lower-case letters, digits or hyphens/i)).toBeInTheDocument();
    expect(screen.getByText(/valid ipv4, ipv6 address or hostname/i)).toBeInTheDocument();
    expect(serversApi.createServer).not.toHaveBeenCalled();
  });

  it('registers a node with the selected environment, type and format', async () => {
    serversApi.createServer.mockResolvedValue({ data: {} });
    const onSaved = vi.fn();
    const onClose = vi.fn();
    const user = userEvent.setup();
    renderWithProviders(<ServerFormModal onClose={onClose} onSaved={onSaved} />);
    await fill(user);
    await user.selectOptions(screen.getByLabelText('Environment'), 'DR');
    await user.selectOptions(screen.getByLabelText('Server type'), 'PAYMENT_GATEWAY');
    await user.selectOptions(screen.getByLabelText(/^log format/i), 'XML_BRACKETED');
    await user.type(screen.getByLabelText('Description'), 'Card switch');
    await user.click(screen.getByRole('button', { name: 'Register server' }));

    await waitFor(() => expect(serversApi.createServer).toHaveBeenCalledWith({
      name: 'nib-cards-srv01', displayName: 'Nib Cards Gateway', ipAddress: '10.10.50.5',
      environment: 'DR', serverType: 'PAYMENT_GATEWAY', logFormat: 'XML_BRACKETED', description: 'Card switch',
      fileNamePatterns: null, timeZone: null, minLevel: null, expectedIntervalMinutes: null, pipelineOrder: null, terminalHop: false, channel: null,
    }));
    expect(onSaved).toHaveBeenCalled();
    expect(onClose).toHaveBeenCalled();
    expect(await screen.findByText('Server nib-cards-srv01 registered.')).toBeInTheDocument();
  });

  it('shows the backend message (e.g. duplicate name) and keeps the dialog open', async () => {
    serversApi.createServer.mockImplementation(conflict('Server already exists: nib-cards-srv01'));
    const onClose = vi.fn();
    const user = userEvent.setup();
    renderWithProviders(<ServerFormModal onClose={onClose} onSaved={vi.fn()} />);
    await fill(user);
    await user.click(screen.getByRole('button', { name: 'Register server' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Server already exists: nib-cards-srv01');
    expect(onClose).not.toHaveBeenCalled();
  });

  it('accepts hostnames and IPv6 addresses', () => {
    expect(isValidAddress('core-db.nibbank.local')).toBe(true);
    expect(isValidAddress('fe80::1')).toBe(true);
    expect(isValidAddress('10.10.10.21')).toBe(true);
    expect(isValidAddress('10.10.10')).toBe(false);
    expect(isValidAddress('host_name!')).toBe(false);
  });
});

describe('ServerFormModal — edit', () => {
  const server = {
    name: 'nib-wso2-esb01', displayName: 'Nib WSO2 ESB', ipAddress: '10.10.20.15', environment: 'PRODUCTION',
    serverType: 'ESB_MIDDLEWARE', logFormat: 'XML_BRACKETED', description: 'ESB',
  };

  it('prefills the form, keeps the name read-only and sends the editable fields and the whole profile', async () => {
    serversApi.updateServer.mockResolvedValue({ data: {} });
    const user = userEvent.setup();
    renderWithProviders(<ServerFormModal server={server} onClose={vi.fn()} onSaved={vi.fn()} />);
    const name = screen.getByLabelText(/node name/i);
    expect(name).toHaveValue('nib-wso2-esb01');
    expect(name).toBeDisabled();
    const display = screen.getByLabelText(/display name/i);
    await user.clear(display);
    await user.type(display, 'WSO2 Enterprise Bus');
    await user.click(screen.getByRole('button', { name: 'Save changes' }));
    await waitFor(() => expect(serversApi.updateServer).toHaveBeenCalledWith('nib-wso2-esb01', {
      displayName: 'WSO2 Enterprise Bus', ipAddress: '10.10.20.15', environment: 'PRODUCTION',
      serverType: 'ESB_MIDDLEWARE', logFormat: 'XML_BRACKETED', description: 'ESB',
      fileNamePatterns: null, timeZone: null, minLevel: null, expectedIntervalMinutes: null, pipelineOrder: null, terminalHop: false, channel: null,
    }));
  });
});

describe('DeleteServerModal', () => {
  const server = { name: 'nib-t24-core01' };

  it('the delete button stays disabled until the exact node name is typed', async () => {
    serversApi.deleteServer.mockResolvedValue({ status: 204 });
    const onDeleted = vi.fn();
    const user = userEvent.setup();
    renderWithProviders(<DeleteServerModal server={server} onClose={vi.fn()} onDeleted={onDeleted} />);
    const button = screen.getByRole('button', { name: 'Delete server' });
    expect(button).toBeDisabled();
    await user.type(screen.getByLabelText(/type the node name to confirm/i), 'nib-t24-core0');
    expect(button).toBeDisabled();
    await user.type(screen.getByLabelText(/type the node name to confirm/i), '1');
    expect(button).toBeEnabled();
    await user.click(button);
    await waitFor(() => expect(serversApi.deleteServer).toHaveBeenCalledWith('nib-t24-core01'));
    expect(onDeleted).toHaveBeenCalledWith('nib-t24-core01');
  });

  it('shows the 409 message when stored logs still reference the node', async () => {
    serversApi.deleteServer.mockImplementation(conflict('Server nib-t24-core01 still has 6 stored log entries'));
    const onClose = vi.fn();
    const user = userEvent.setup();
    renderWithProviders(<DeleteServerModal server={server} onClose={onClose} onDeleted={vi.fn()} />);
    await user.type(screen.getByLabelText(/type the node name to confirm/i), 'nib-t24-core01');
    await user.click(screen.getByRole('button', { name: 'Delete server' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete nib-t24-core01' });
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('still has 6 stored log entries');
    expect(onClose).not.toHaveBeenCalled();
  });
});
