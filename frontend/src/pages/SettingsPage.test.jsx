import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import SettingsPage, {
  VIEWS,
  changedKeys,
  formatBytes,
  groupsForView,
  hiddenKeysOf,
  inView,
  risksOf,
  validate,
  valuesOf,
} from './SettingsPage';
import { settingsApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  settingsApi: { getSettings: vi.fn(), updateSettings: vi.fn(), resetSettings: vi.fn(), updateHidden: vi.fn() },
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
  common: true,
  hidden: false,
  updatedAt: null,
  updatedBy: null,
  ...extra,
});

const catalogue = (overrides = {}) => ({
  data: {
    total: 4,
    hidden: [],
    groups: [
      {
        id: 'ALERT_RULES',
        label: 'Alert rules',
        description: 'Thresholds the scheduled rule evaluation uses.',
        settings: [
          setting(),
          setting({ key: 'alerts.rules.enabled', label: 'Evaluate alert rules', type: 'BOOLEAN', value: 'true', defaultValue: 'true', min: null, max: null, unit: null }),
          // A commissioning value: set once against the bank's hardware, so it waits under All.
          setting({ key: 'alerts.rules.window-seconds', label: 'Error burst window', value: '60', defaultValue: '60', min: 10, max: 3600, unit: 'seconds', common: false }),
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
  settingsApi.updateHidden.mockReset();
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

describe('which settings the page shows', () => {
  const hiddenCatalogue = () => {
    const data = catalogue().data;
    const groups = data.groups.map((g) => ({
      ...g,
      settings: g.settings.map((x) => (x.key === 'alerts.rules.burst-threshold' ? { ...x, hidden: true } : x)),
    }));
    return { data: { ...data, groups, hidden: ['alerts.rules.burst-threshold'] } };
  };

  it('opens on the common parameters, with the rest one click away under All', async () => {
    const user = userEvent.setup();
    render();
    expect(await screen.findByLabelText('Error burst threshold')).toBeInTheDocument();
    expect(screen.queryByLabelText('Error burst window')).not.toBeInTheDocument();

    await user.click(screen.getByRole('radio', { name: 'All (4)' }));
    expect(await screen.findByLabelText('Error burst window')).toBeInTheDocument();
    expect(screen.getByLabelText('Error burst threshold')).toBeInTheDocument();
  });

  it('counts each view in its own tab', async () => {
    render();
    expect(await screen.findByRole('radio', { name: 'Common (3)' })).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: 'All (4)' })).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: 'Hidden (0)' })).toBeInTheDocument();
  });

  it('hides a parameter from this administrator\'s page and says it still works', async () => {
    const user = userEvent.setup();
    settingsApi.updateHidden.mockResolvedValue(hiddenCatalogue());
    render();

    await user.click(await screen.findByRole('button', { name: 'Hide Error burst threshold' }));
    await waitFor(() => expect(settingsApi.updateHidden).toHaveBeenCalledWith(['alerts.rules.burst-threshold']));
    expect(await screen.findByText(/It keeps working as it is/)).toBeInTheDocument();
    expect(screen.queryByLabelText('Error burst threshold')).not.toBeInTheDocument();
    expect(screen.getByRole('radio', { name: 'Hidden (1)' })).toBeInTheDocument();
  });

  it('lists what was hidden and brings one back', async () => {
    const user = userEvent.setup();
    settingsApi.getSettings.mockResolvedValue(hiddenCatalogue());
    settingsApi.updateHidden.mockResolvedValue(catalogue());
    render();

    await user.click(await screen.findByRole('radio', { name: 'Hidden (1)' }));
    expect(await screen.findByText('Error burst threshold')).toBeInTheDocument();
    // Hidden is a list to tidy, not a form: the value is shown but cannot be typed over.
    expect(screen.queryByLabelText('Error burst threshold')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Show' }));
    await waitFor(() => expect(settingsApi.updateHidden).toHaveBeenCalledWith([]));
    expect(await screen.findByText(/back on your settings page/)).toBeInTheDocument();
  });

  it('shows everything again in one step', async () => {
    const user = userEvent.setup();
    settingsApi.getSettings.mockResolvedValue(hiddenCatalogue());
    settingsApi.updateHidden.mockResolvedValue(catalogue());
    render();

    await user.click(await screen.findByRole('radio', { name: 'Hidden (1)' }));
    await user.click(screen.getByRole('button', { name: 'Show all' }));
    await waitFor(() => expect(settingsApi.updateHidden).toHaveBeenCalledWith([]));
    expect(await screen.findByText(/Every parameter is on your settings page again/)).toBeInTheDocument();
  });

  it('drops the unsaved change on a parameter that is hidden, and keeps the others', async () => {
    const user = userEvent.setup();
    settingsApi.updateHidden.mockResolvedValue(hiddenCatalogue());
    render();

    const hiddenSoon = await screen.findByLabelText('Error burst threshold');
    await user.clear(hiddenSoon);
    await user.type(hiddenSoon, '99');
    const kept = screen.getByLabelText('Recipients');
    await user.clear(kept);
    await user.type(kept, 'noc@nibbank.et');
    expect(screen.getByText('2 unsaved changes. Nothing takes effect until you save.')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Hide Error burst threshold' }));
    expect(await screen.findByText(/unsaved change was dropped/)).toBeInTheDocument();
    // The edit in another group survived the round trip; the hidden one did not.
    expect(screen.getByText('1 unsaved change. Nothing takes effect until you save.')).toBeInTheDocument();
    expect(screen.getByLabelText('Recipients (unsaved)')).toHaveValue('noc@nibbank.et');

    settingsApi.updateSettings.mockResolvedValue({ data: { ...hiddenCatalogue().data, changed: ['alerts.email.to'] } });
    await user.click(screen.getByRole('button', { name: 'Save changes' }));
    await waitFor(() => expect(settingsApi.updateSettings).toHaveBeenCalledWith({ 'alerts.email.to': 'noc@nibbank.et' }));
  });

  it('says so when a parameter could not be hidden, and leaves the page alone', async () => {
    const user = userEvent.setup();
    settingsApi.updateHidden.mockRejectedValue({ response: { data: { message: 'Database unavailable.' } } });
    render();

    await user.click(await screen.findByRole('button', { name: 'Hide Error burst threshold' }));
    expect(await screen.findByText('Database unavailable.')).toBeInTheDocument();
    expect(screen.getByLabelText('Error burst threshold')).toBeInTheDocument();
  });

  it('offers the way back when every everyday parameter has been hidden', async () => {
    const user = userEvent.setup();
    const data = catalogue().data;
    const groups = data.groups.map((g) => ({ ...g, settings: g.settings.map((x) => ({ ...x, hidden: x.common })) }));
    settingsApi.getSettings.mockResolvedValue({ data: { ...data, groups } });
    settingsApi.updateHidden.mockResolvedValue(catalogue());
    render();

    expect(await screen.findByText('You have hidden the everyday parameters')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Show all' }));
    await waitFor(() => expect(settingsApi.updateHidden).toHaveBeenCalledWith([]));
  });
});

describe('view helpers', () => {
  const common = setting({ key: 'a', common: true, hidden: false });
  const rare = setting({ key: 'b', common: false, hidden: false });
  const put_away = setting({ key: 'c', common: true, hidden: true });

  it('keeps a hidden setting out of Common and All, whatever else it is', () => {
    expect(inView(common, VIEWS.COMMON)).toBe(true);
    expect(inView(rare, VIEWS.COMMON)).toBe(false);
    expect(inView(rare, VIEWS.ALL)).toBe(true);
    expect(inView(put_away, VIEWS.COMMON)).toBe(false);
    expect(inView(put_away, VIEWS.ALL)).toBe(false);
    expect(inView(put_away, VIEWS.HIDDEN)).toBe(true);
    expect(inView(common, VIEWS.HIDDEN)).toBe(false);
  });

  it('drops a group with nothing left to show in this view', () => {
    const groups = [
      { id: 'ONE', label: 'One', settings: [common, put_away] },
      { id: 'TWO', label: 'Two', settings: [rare] },
    ];
    expect(groupsForView(groups, VIEWS.COMMON).map((g) => g.id)).toEqual(['ONE']);
    expect(groupsForView(groups, VIEWS.COMMON)[0].settings.map((s) => s.key)).toEqual(['a']);
    expect(groupsForView(groups, VIEWS.ALL).map((g) => g.id)).toEqual(['ONE', 'TWO']);
    expect(groupsForView(groups, VIEWS.HIDDEN).map((g) => g.id)).toEqual(['ONE']);
  });

  it('reports the hidden set the way the API wants it back', () => {
    expect(hiddenKeysOf([{ id: 'ONE', settings: [common, put_away, rare] }])).toEqual(['c']);
  });

  it('never counts a hidden setting as an unsaved change', () => {
    const groups = [{ id: 'ONE', settings: [common, put_away] }];
    expect(changedKeys(groups, { a: '9', c: '9' })).toEqual(['a']);
  });
});

describe('settings form helpers', () => {
  const groups = catalogue().data.groups;

  it('reads the current value of every setting', () => {
    expect(valuesOf(groups)).toEqual({
      'alerts.rules.burst-threshold': '5',
      'alerts.rules.enabled': 'true',
      'alerts.rules.window-seconds': '60',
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
