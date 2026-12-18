import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import SettingsPage, { changedKeys, formatBytes, risksOf, validate, valuesOf } from './SettingsPage';
import { settingsApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  settingsApi: { getSettings: vi.fn(), updateSettings: vi.fn(), resetSettings: vi.fn() },
}));

const setting = (extra) => ({
  key: 'alerts.rules.burst-threshold',
  label: 'Error burst threshold',
  description: 'More ERROR or CRITICAL lines than this raises a BURST alert.',
  type: 'INTEGER',
  value: '5',
  defaultValue: '5',
  min: 1,
  max: 10000,
  unit: 'entries',
  updatedAt: null,
  updatedBy: null,
  ...extra,
});

const catalogue = (overrides = {}) => ({
  data: {
    total: 3,
    groups: [
      {
        id: 'ALERT_RULES',
        label: 'Alert rules',
        description: 'Thresholds the scheduled rule evaluation uses.',
        settings: [
          setting(),
          setting({ key: 'alerts.rules.enabled', label: 'Evaluate alert rules', type: 'BOOLEAN', value: 'true', defaultValue: 'true', min: null, max: null, unit: null }),
        ],
      },
      {
        id: 'ALERT_EMAIL',
        label: 'Alert e-mail',
        description: 'Where alert notifications are sent.',
        settings: [
          setting({ key: 'alerts.email.to', label: 'Recipients', type: 'EMAIL_LIST', value: 'operations@nibbank.et',
            defaultValue: 'operations@nibbank.et', min: null, max: null, unit: null, updatedAt: '2026-12-01T09:30:00', updatedBy: 'tiruwork' }),
        ],
      },
    ],
    ...overrides,
  },
});

const render = () => renderWithProviders(<SettingsPage />, { user: PERSONAS.admin });

beforeEach(() => {
  settingsApi.getSettings.mockReset().mockResolvedValue(catalogue());
  settingsApi.updateSettings.mockReset();
  settingsApi.resetSettings.mockReset();
});

describe('SettingsPage', () => {
  it('renders every group with its current values, defaults and last change', async () => {
    render();
    expect(await screen.findByText('Alert rules')).toBeInTheDocument();
    expect(screen.getByText('Alert e-mail')).toBeInTheDocument();
    expect(screen.getByLabelText('Error burst threshold')).toHaveValue('5');
    expect(screen.getByText(/Default 5 entries\./)).toBeInTheDocument();
    expect(screen.getByText(/Changed by tiruwork on 2026-12-01 09:30\./)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Save changes' })).toBeDisabled();
  });

  it('saves only the parameters that changed and reports the result', async () => {
    const user = userEvent.setup();
    settingsApi.updateSettings.mockResolvedValue({
      data: { ...catalogue().data, changed: ['alerts.rules.burst-threshold'] },
    });
    render();
    const field = await screen.findByLabelText('Error burst threshold');
    await user.clear(field);
    await user.type(field, '12');
    expect(screen.getByText('1 unsaved change. Nothing takes effect until you save.')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Save changes' }));
    await waitFor(() => expect(settingsApi.updateSettings).toHaveBeenCalledWith({ 'alerts.rules.burst-threshold': '12' }));
    expect(await screen.findByText(/1 setting saved/)).toBeInTheDocument();
  });

  it('refuses to save a value outside its range and says why', async () => {
    const user = userEvent.setup();
    render();
    const field = await screen.findByLabelText('Error burst threshold');
    await user.clear(field);
    await user.type(field, '0');
    expect(await screen.findByText('Must be at least 1 entries.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Save changes' })).toBeDisabled();
    expect(settingsApi.updateSettings).not.toHaveBeenCalled();
  });

  it('switches a flag and keeps the server value when saving fails', async () => {
    const user = userEvent.setup();
    settingsApi.updateSettings.mockRejectedValue({ response: { data: { message: 'Nope.' } } });
    render();
    await user.click(await screen.findByRole('switch', { name: /On/ }));
    await user.click(screen.getByRole('button', { name: 'Save changes' }));
    await waitFor(() => expect(settingsApi.updateSettings).toHaveBeenCalledWith({ 'alerts.rules.enabled': 'false' }));
    expect(await screen.findByText('Nope.')).toBeInTheDocument();
  });

  it('restoring the defaults asks first', async () => {
    const user = userEvent.setup();
    settingsApi.resetSettings.mockResolvedValue(catalogue());
    render();
    await user.click(await screen.findByRole('button', { name: 'Restore defaults' }));
    const dialog = screen.getByRole('dialog', { name: 'Restore the shipped defaults' });
    await user.click(within(dialog).getByRole('button', { name: 'Restore defaults' }));
    await waitFor(() => expect(settingsApi.resetSettings).toHaveBeenCalledTimes(1));
    expect(await screen.findByText('Every parameter is back to its shipped default.')).toBeInTheDocument();
  });

  it('shows why the settings could not be loaded and retries', async () => {
    const user = userEvent.setup();
    settingsApi.getSettings.mockRejectedValueOnce({ response: { data: { message: 'Database unavailable.' } } });
    render();
    expect(await screen.findByText('Database unavailable.')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Try again|Retry/i }));
    expect(await screen.findByText('Alert rules')).toBeInTheDocument();
  });
});

describe('settings form helpers', () => {
  const groups = catalogue().data.groups;

  it('reads the current value of every setting', () => {
    expect(valuesOf(groups)).toEqual({
      'alerts.rules.burst-threshold': '5',
      'alerts.rules.enabled': 'true',
      'alerts.email.to': 'operations@nibbank.et',
    });
  });

  it('reports only what differs from the stored value', () => {
    const values = { ...valuesOf(groups), 'alerts.rules.burst-threshold': ' 5 ', 'alerts.email.to': 'noc@nibbank.et' };
    expect(changedKeys(groups, values)).toEqual(['alerts.email.to']);
  });

  it('validates each value domain', () => {
    expect(validate(setting(), '7')).toBeNull();
    expect(validate(setting(), '')).toBe('A value is required.');
    expect(validate(setting(), '2.5')).toBe('Enter a whole number.');
    expect(validate(setting(), '20000')).toBe('Must not be more than 10000 entries.');
    expect(validate(setting({ type: 'EMAIL_LIST' }), 'a@b.et, c@d.et')).toBeNull();
    expect(validate(setting({ type: 'EMAIL_LIST' }), 'a@b.et, nope')).toMatch(/e-mail addresses/);
    expect(validate(setting({ type: 'CRON' }), '0 30 2 * * *')).toBeNull();
    expect(validate(setting({ type: 'CRON' }), '0 30 2')).toMatch(/six fields/);
  });
});

describe('risky values', () => {
  const diskGroups = [{
    id: 'INGESTION',
    label: 'Ingestion',
    description: 'Limits on delivered files.',
    settings: [setting({
      key: 'ingestion.min-free-bytes', label: 'Minimum free disk', type: 'LONG',
      value: '2147483648', defaultValue: '2147483648', min: 0, max: null, unit: 'bytes',
    })],
  }];

  const securityGroups = [{
    id: 'SECURITY',
    label: 'Sign-in',
    description: 'Lockout policy.',
    settings: [
      setting({ key: 'security.login.max-attempts-per-user', label: 'Failed sign-ins per account', value: '5', defaultValue: '5', min: 1, max: 100, unit: 'attempts' }),
      setting({ key: 'security.login.max-attempts-per-ip', label: 'Failed sign-ins per address', value: '50', defaultValue: '50', min: 1, max: 1000000, unit: 'attempts' }),
      setting({ key: 'security.login.lock-minutes', label: 'Lockout duration', value: '15', defaultValue: '15', min: 1, max: 1440, unit: 'minutes' }),
    ],
  }];

  const retentionGroups = [{
    id: 'RETENTION',
    label: 'Data retention',
    description: 'How long data is kept.',
    settings: [
      setting({ key: 'retention.enabled', label: 'Delete data on a schedule', type: 'BOOLEAN', value: 'true', defaultValue: 'false', min: null, max: null, unit: null }),
      setting({ key: 'retention.logs-days', label: 'Keep log entries', value: '365', defaultValue: '365', min: 1, max: 3650, unit: 'days' }),
    ],
  }];

  it('warns when the low-disk floor is above the free space actually left', () => {
    const values = { 'ingestion.min-free-bytes': '900000000000' };
    const risks = risksOf(diskGroups, values, { diskFreeBytes: 10 * 1024 ** 3 });
    expect(risks).toHaveLength(1);
    expect(risks[0].key).toBe('ingestion.min-free-bytes');
    expect(risks[0].message).toContain('10.0 GB');
    expect(risks[0].message).toContain('DOWN');
  });

  it('stays quiet when the floor is below the free space, or when free space is unknown', () => {
    const values = { 'ingestion.min-free-bytes': '1024' };
    expect(risksOf(diskGroups, values, { diskFreeBytes: 10 * 1024 ** 3 })).toEqual([]);
    expect(risksOf(diskGroups, { 'ingestion.min-free-bytes': '900000000000' }, {})).toEqual([]);
  });

  it('warns about a lockout that one mistyped password would trigger', () => {
    const risks = risksOf(securityGroups, { 'security.login.max-attempts-per-user': '1' }, {});
    expect(risks).toHaveLength(1);
    expect(risks[0].message).toContain('15 minutes');
  });

  it('warns that a tight per-address limit catches everyone sharing it', () => {
    const risks = risksOf(securityGroups, { 'security.login.max-attempts-per-ip': '3' }, {});
    expect(risks[0].message).toContain('administrators included');
  });

  it('warns only when a retention period is shortened and retention is on', () => {
    expect(risksOf(retentionGroups, { 'retention.logs-days': '30' }, {})[0].message).toContain('permanently');
    expect(risksOf(retentionGroups, { 'retention.logs-days': '400' }, {})).toEqual([]);
    expect(risksOf(retentionGroups, { 'retention.enabled': 'false', 'retention.logs-days': '30' }, {})).toEqual([]);
  });

  it('asks for confirmation before saving a risky change, and saves once confirmed', async () => {
    const user = userEvent.setup();
    settingsApi.getSettings.mockResolvedValue({ data: { total: 1, groups: securityGroups, context: {} } });
    settingsApi.updateSettings.mockResolvedValue({ data: { total: 1, groups: securityGroups, context: {}, changed: ['security.login.max-attempts-per-user'] } });
    render();

    const field = await screen.findByLabelText('Failed sign-ins per account');
    await user.clear(field);
    await user.type(field, '1');

    await user.click(screen.getByRole('button', { name: /save changes/i }));
    expect(settingsApi.updateSettings).not.toHaveBeenCalled();

    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText(/Failed sign-ins per account/)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: /save anyway/i }));

    await waitFor(() => expect(settingsApi.updateSettings).toHaveBeenCalledWith({ 'security.login.max-attempts-per-user': '1' }));
  });

  it('formats byte counts for comparison with a free-space figure', () => {
    expect(formatBytes(512)).toBe('512 bytes');
    expect(formatBytes(2 * 1024 ** 3)).toBe('2.0 GB');
    expect(formatBytes(null)).toBeNull();
  });
});
