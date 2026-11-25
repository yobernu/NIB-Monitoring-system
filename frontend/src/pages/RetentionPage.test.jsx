import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import RetentionPage, { CONFIRM_WORD, cutoffDate } from './RetentionPage';
import { adminApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

const telemetry = vi.hoisted(() => ({ value: { refreshAll: vi.fn() } }));
vi.mock('../state/TelemetryProvider', () => ({ useTelemetry: () => telemetry.value, useVisiblePolling: () => {} }));
vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  adminApi: { getRetention: vi.fn(), runRetention: vi.fn() },
}));

const policy = (extra = {}) => ({
  data: {
    enabled: true, logsDays: 180, tracesDays: 180, alertsDays: 365, archiveDays: 30, schedule: '0 30 2 * * *',
    neverPurged: ['pii_audit_logs', 'incidents', 'users'], archivesNeverPurged: ['failed/'], lastRun: null, ...extra,
  },
});

const render = () => renderWithProviders(<RetentionPage />, { user: PERSONAS.admin });

beforeEach(() => {
  adminApi.getRetention.mockReset().mockResolvedValue(policy());
  adminApi.runRetention.mockReset();
  telemetry.value.refreshAll.mockReset();
});

describe('RetentionPage', () => {
  it('shows the policy with its cut-off dates and what is never purged', async () => {
    render();
    expect(await screen.findAllByText('180 days')).toHaveLength(2);
    expect(screen.getByText('30 days')).toBeInTheDocument();
    expect(screen.getByText(`Older than ${cutoffDate(180)}`)).toBeInTheDocument();
    const never = screen.getByRole('group', { name: 'Data that is never purged' });
    expect(within(never).getByText('pii_audit_logs')).toBeInTheDocument();
    expect(within(never).getByText('failed/')).toBeInTheDocument();
    expect(screen.getByText('No purge has run since the service started.')).toBeInTheDocument();
  });

  it('a purge needs the typed confirmation, then reports what was removed', async () => {
    adminApi.runRetention.mockResolvedValue({ data: { logsDeleted: 1200, tracesDeleted: 30, hopsDeleted: 90, alertsDeleted: 4, jobsDeleted: 2, filesDeleted: 7 } });
    const user = userEvent.setup();
    render();
    await user.click(await screen.findByRole('button', { name: 'Run purge now' }));
    const dialog = screen.getByRole('dialog', { name: 'Run data purge now' });
    const purge = within(dialog).getByRole('button', { name: 'Purge' });
    expect(purge).toBeDisabled();
    await user.type(within(dialog).getByLabelText(`Type ${CONFIRM_WORD} to confirm`), 'purge');
    expect(purge).toBeDisabled();
    await user.clear(within(dialog).getByLabelText(`Type ${CONFIRM_WORD} to confirm`));
    await user.type(within(dialog).getByLabelText(`Type ${CONFIRM_WORD} to confirm`), CONFIRM_WORD);
    await user.click(purge);
    await waitFor(() => expect(adminApi.runRetention).toHaveBeenCalledTimes(1));
    expect(await screen.findByText('Purge finished: 1,200 log entries and 7 archived files removed.')).toBeInTheDocument();
    expect(adminApi.getRetention).toHaveBeenCalledTimes(2);
    expect(telemetry.value.refreshAll).toHaveBeenCalled();
  });

  it('a refused purge keeps the dialog open with the reason', async () => {
    adminApi.runRetention.mockRejectedValue({ response: { status: 409, data: { message: 'A retention purge is already running' } } });
    const user = userEvent.setup();
    render();
    await user.click(await screen.findByRole('button', { name: 'Run purge now' }));
    const dialog = screen.getByRole('dialog', { name: 'Run data purge now' });
    await user.type(within(dialog).getByLabelText(`Type ${CONFIRM_WORD} to confirm`), CONFIRM_WORD);
    await user.click(within(dialog).getByRole('button', { name: 'Purge' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('already running');
  });

  it('a disabled policy says so and offers no purge', async () => {
    adminApi.getRetention.mockResolvedValue(policy({ enabled: false }));
    render();
    expect(await screen.findByText(/Retention is disabled on this deployment/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Run purge now' })).toBeDisabled();
  });

  it('a load failure is reported with Retry', async () => {
    adminApi.getRetention.mockRejectedValueOnce({ response: { status: 500, data: { message: 'down' } } });
    const user = userEvent.setup();
    render();
    expect(await screen.findByText('Retention policy unavailable')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /retry/i }));
    expect(await screen.findByRole('button', { name: 'Run purge now' })).toBeInTheDocument();
  });

  it('the last run is shown', async () => {
    adminApi.getRetention.mockResolvedValue(policy({ lastRun: { finishedAt: '2026-11-25T02:30:05', triggeredBy: 'scheduler', logsDeleted: 5, tracesDeleted: 1, hopsDeleted: 2, alertsDeleted: 0, jobsDeleted: 0, filesDeleted: 3 } }));
    render();
    expect(await screen.findByText('2026-11-25 02:30:05 · by scheduler')).toBeInTheDocument();
  });
});
