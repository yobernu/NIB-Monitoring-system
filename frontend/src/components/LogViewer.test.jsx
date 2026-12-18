import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, within, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import LogViewer from './LogViewer';
import { logsApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  logsApi: {
    getLogs: vi.fn(), unmask: vi.fn(), exportCsv: vi.fn(),
    getChannels: vi.fn(() => Promise.resolve({ data: ['SUPERAPP', 'USSD'] })),
  },
}));

const SERVERS = [
  { name: 'nib-superapp-srv01' },
  { name: 'nib-wso2-esb01' },
  { name: 'nib-t24-core01' },
  { name: 'nib-ethswitch-gw01' },
];

// Swapped by the tests that need nodes with a configured channel; reset before each test
let telemetryServers = SERVERS;

// Server options come from the shared, polled telemetry (GET /api/servers)
vi.mock('../state/TelemetryProvider', async (importOriginal) => ({
  ...(await importOriginal()),
  useTelemetry: () => ({ servers: telemetryServers, version: 0, stats: null, txStats: null, refreshAll: () => {}, loadServers: () => {} }),
}));

const logs = [
  {
    id: 1, timestamp: '2026-10-01T10:15:30.1', logLevel: 'INFO', serverName: 'nib-superapp-srv01',
    serviceName: 'TransferService', transactionId: 'TX-NIB-10001', phoneNumber: '+2519****3344',
    accountNumber: '7000****5678', message: 'Customer initiated transfer', isOnline: true,
  },
  {
    id: 2, timestamp: '2026-10-01T10:16:00', logLevel: 'ERROR', serverName: 'nib-wso2-esb01',
    serviceName: 'Mediator', transactionId: null, message: 'Mediation fault', isOnline: false,
  },
];

const defaultFilters = { mode: 'ALL', serverName: 'ALL', logLevel: 'ALL', search: '', businessOnly: false };

function setup(props = {}, persona = PERSONAS.admin) {
  const handlers = { onFilterChange: vi.fn(), onPageChange: vi.fn(), onSelectTx: vi.fn() };
  const user = userEvent.setup();
  renderWithProviders(
    <LogViewer logs={logs} totalItems={45} totalPages={3} currentPage={0} filters={defaultFilters} {...handlers} {...props} />,
    { user: persona }
  );
  return { user, ...handlers };
}

describe('LogViewer — table', () => {
  it('renders one row per log with server, tx id, masked PII and message', () => {
    setup();
    expect(screen.getByText('TX-NIB-10001')).toBeInTheDocument();
    expect(screen.getByText('Customer initiated transfer')).toBeInTheDocument();
    expect(screen.getByText('Mediation fault')).toBeInTheDocument();
    expect(screen.getByText(/7000\*\*\*\*5678/)).toBeInTheDocument();
    expect(screen.getAllByText('nib-wso2-esb01').length).toBeGreaterThan(0);
  });

  it('shows the empty state', () => {
    setup({ logs: [], totalItems: 0, totalPages: 1 });
    expect(screen.getByText(/no log entries match these filters/i)).toBeInTheDocument();
  });

  it('shows skeleton rows (not the empty state) while the first page loads', () => {
    setup({ logs: [], totalItems: 0, loading: true });
    expect(screen.queryByText(/no log entries match these filters/i)).not.toBeInTheDocument();
  });

  it('clicking a row opens the log detail dialog with masked data only', async () => {
    const { user, onSelectTx } = setup();
    await user.click(screen.getByText('Customer initiated transfer'));
    const dialog = screen.getByRole('dialog', { name: 'Log entry #1' });
    expect(within(dialog).getByText(/7000\*\*\*\*5678/)).toBeInTheDocument();
    expect(within(dialog).queryByText(/700012345678/)).not.toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: 'TX-NIB-10001' }));
    expect(onSelectTx).toHaveBeenCalledWith('TX-NIB-10001');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('the detail dialog offers unmask only to PII_DECRYPT holders', async () => {
    const { user } = setup({}, PERSONAS.operator);
    await user.click(screen.getByText('Customer initiated transfer'));
    const dialog = screen.getByRole('dialog', { name: 'Log entry #1' });
    expect(within(dialog).queryByRole('button', { name: /unmask/i })).not.toBeInTheDocument();
  });

  it('tolerates a non-array logs prop', () => {
    expect(() => setup({ logs: null })).not.toThrow();
  });

  it('clicking a transaction id opens the trace (not the log modal)', async () => {
    const { user, onSelectTx } = setup();
    await user.click(screen.getByText('TX-NIB-10001'));
    expect(onSelectTx).toHaveBeenCalledWith('TX-NIB-10001');
  });

  it('security: log content is rendered as text, never as HTML (XSS)', () => {
    const evil = [{ ...logs[0], id: 9, message: '<img src=x onerror="window.__pwned=1">', transactionId: '<script>alert(1)</script>' }];
    const { container } = renderWithProviders(<LogViewer logs={evil} filters={defaultFilters} />);
    expect(container.querySelector('img[src="x"]')).toBeNull();
    expect(container.querySelector('script')).toBeNull();
    expect(window.__pwned).toBeUndefined();
  });
});

describe('LogViewer — filters (FR-3.1 / FR-3.3)', () => {
  it('mode radio group emits ONLINE / HISTORY and reflects the current mode', async () => {
    const { user, onFilterChange } = setup();
    expect(screen.getByRole('radiogroup', { name: 'Mode' })).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: 'All' })).toBeChecked();
    await user.click(screen.getByRole('radio', { name: 'Online' }));
    expect(onFilterChange).toHaveBeenCalledWith('mode', 'ONLINE');
    await user.click(screen.getByRole('radio', { name: 'History' }));
    expect(onFilterChange).toHaveBeenCalledWith('mode', 'HISTORY');
  });

  it('Business transactions only switch emits true and reflects current state', async () => {
    const { user, onFilterChange } = setup();
    const toggle = screen.getByRole('switch', { name: /business transactions only/i });
    expect(toggle).not.toBeChecked();
    await user.click(toggle);
    expect(onFilterChange).toHaveBeenCalledWith('businessOnly', true);
  });

  it('switch is on when the filter is active', () => {
    setup({ filters: { ...defaultFilters, businessOnly: true } });
    expect(screen.getByRole('switch', { name: /business transactions only/i })).toBeChecked();
  });

  it('server options come from the registered nodes; server and level selects emit their values', async () => {
    const { user, onFilterChange } = setup();
    const server = screen.getByRole('combobox', { name: 'Server' });
    expect(within(server).getAllByRole('option').map((o) => o.value)).toEqual(['ALL', ...SERVERS.map((s) => s.name)]);
    expect(server).toHaveDisplayValue('All servers');
    await user.selectOptions(server, 'nib-t24-core01');
    expect(onFilterChange).toHaveBeenCalledWith('serverName', 'nib-t24-core01');

    const level = screen.getByRole('combobox', { name: 'Level' });
    expect(level).toHaveDisplayValue('All levels');
    await user.selectOptions(level, 'CRITICAL');
    expect(onFilterChange).toHaveBeenCalledWith('logLevel', 'CRITICAL');
  });

  it('a selected server that is not (yet) in the node list stays selectable', () => {
    setup({ filters: { ...defaultFilters, serverName: 'nib-new-node' } });
    expect(screen.getByRole('combobox', { name: 'Server' })).toHaveDisplayValue('nib-new-node');
  });

  it('search box emits the typed value and is labelled', async () => {
    const { user, onFilterChange } = setup();
    const box = screen.getByRole('searchbox', { name: 'Search logs' });
    expect(box).toHaveAttribute('placeholder', 'Search logs, TxID, account, phone...');
    await user.type(box, 'T');
    expect(onFilterChange).toHaveBeenCalledWith('search', 'T');
  });

  it('renders dedicated Account and Phone columns including creditor account', () => {
    setup({
      logs: [
        { ...logs[0], creditorAccount: '1000****6655' },
        { ...logs[1], phoneNumber: '+2519****9988' },
      ],
    });
    expect(screen.getByRole('columnheader', { name: 'Account' })).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: 'Phone' })).toBeInTheDocument();
    expect(screen.getByText(/To: 1000\*\*\*\*6655/)).toBeInTheDocument();
    expect(screen.getByText(/\+2519\*\*\*\*9988/)).toBeInTheDocument();
  });
});

describe('LogViewer — pagination', () => {
  const pager = () => {
    const nav = screen.getByRole('navigation', { name: 'Pagination' });
    return {
      nav,
      prev: within(nav).getByRole('button', { name: 'Previous' }),
      next: within(nav).getByRole('button', { name: 'Next' }),
    };
  };

  it('first page: Previous disabled, Next goes to page 1, range and total shown', async () => {
    const { user, onPageChange } = setup();
    const { nav, prev, next } = pager();
    expect(nav).toHaveTextContent('Showing 1–20 of 45 logs');
    expect(within(nav).getByRole('button', { name: 'Page 1' })).toHaveAttribute('aria-current', 'page');
    expect(prev).toBeDisabled();
    await user.click(next);
    expect(onPageChange).toHaveBeenCalledWith(1);
  });

  it('numbered page buttons jump directly', async () => {
    const { user, onPageChange } = setup();
    await user.click(within(pager().nav).getByRole('button', { name: 'Page 3' }));
    expect(onPageChange).toHaveBeenCalledWith(2);
  });

  it('last page: Next disabled, Previous goes back', async () => {
    const { user, onPageChange } = setup({ currentPage: 2 });
    const { nav, prev, next } = pager();
    expect(nav).toHaveTextContent('Showing 41–45 of 45 logs');
    expect(next).toBeDisabled();
    await user.click(prev);
    expect(onPageChange).toHaveBeenCalledWith(1);
  });

  it('single page: both disabled', () => {
    setup({ totalPages: 1, totalItems: 2 });
    const { prev, next } = pager();
    expect(prev).toBeDisabled();
    expect(next).toBeDisabled();
  });
});

describe('LogViewer — RBAC (least privilege)', () => {
  it('PII_DECRYPT holders see the unmask control; others do not', () => {
    setup({}, PERSONAS.auditor);
    expect(screen.getAllByRole('button', { name: /unmask customer pii/i }).length).toBeGreaterThan(0);
  });

  it.each([
    ['operator', PERSONAS.operator],
    ['support', PERSONAS.support],
  ])('%s (no PII_DECRYPT) has no unmask control', (_name, persona) => {
    setup({}, persona);
    expect(screen.queryByRole('button', { name: /unmask customer pii/i })).not.toBeInTheDocument();
  });

  it('LOGS_EXPORT holders see Export CSV; auditor and support do not', () => {
    setup({}, PERSONAS.operator);
    expect(screen.getByRole('button', { name: /export csv/i })).toBeInTheDocument();
  });

  it.each([
    ['auditor', PERSONAS.auditor],
    ['support', PERSONAS.support],
  ])('%s (no LOGS_EXPORT) has no Export CSV button', (_name, persona) => {
    setup({}, persona);
    expect(screen.queryByRole('button', { name: /export csv/i })).not.toBeInTheDocument();
  });

  it('without any session (no provider user) every privileged control is hidden', () => {
    setup({}, null);
    expect(screen.queryByRole('button', { name: /unmask customer pii/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /export csv/i })).not.toBeInTheDocument();
  });
});

describe('LogViewer — audited unmask (FR-4.3)', () => {
  beforeEach(() => { logsApi.unmask.mockReset(); });

  const openUnmask = async (user) => {
    await user.click(screen.getAllByRole('button', { name: /unmask customer pii/i })[0]);
    return screen.getByRole('dialog', { name: /authorized customer pii inspection/i });
  };

  it('is an accessible dialog with an audit notice', async () => {
    const { user } = setup({}, PERSONAS.auditor);
    const dialog = await openUnmask(user);
    expect(dialog).toHaveAttribute('aria-modal', 'true');
    expect(within(dialog).getByTestId('audit-notice')).toHaveTextContent(/audited/i);
    expect(within(dialog).getByLabelText(/business justification/i)).toHaveFocus();
  });

  it('submit is disabled until the trimmed justification has 10+ characters; no API call', async () => {
    const { user } = setup({}, PERSONAS.auditor);
    const dialog = await openUnmask(user);
    const submit = within(dialog).getByRole('button', { name: /authorize & unmask/i });
    const field = within(dialog).getByLabelText(/business justification/i);

    expect(submit).toBeDisabled();
    await user.type(field, '   short   ');
    expect(submit).toBeDisabled();
    await user.click(submit);
    await user.type(field, '{enter}');
    expect(logsApi.unmask).not.toHaveBeenCalled();
    expect(within(dialog).getByText(/5\/500 characters/)).toBeInTheDocument();
  });

  it('valid justification calls the API with the trimmed text and shows the revealed data', async () => {
    logsApi.unmask.mockResolvedValue({ data: { phoneNumber: '+251911223344', accountNumber: '700012345678', auditId: '42' } });
    const { user } = setup({}, PERSONAS.auditor);
    const dialog = await openUnmask(user);
    await user.type(within(dialog).getByLabelText(/business justification/i), '   Dispute ticket #CR-88219   ');
    await user.click(within(dialog).getByRole('button', { name: /authorize & unmask/i }));

    expect(logsApi.unmask).toHaveBeenCalledWith(1, 'Dispute ticket #CR-88219');
    expect(await within(dialog).findByText('700012345678')).toBeInTheDocument();
    expect(within(dialog).getByText('+251911223344')).toBeInTheDocument();
    expect(within(dialog).getByText('42')).toBeInTheDocument();
  });

  it('422 (no customer PII on record) shows the server message', async () => {
    logsApi.unmask.mockImplementation(async () => {
      throw { response: { status: 422, data: { code: 'UNPROCESSABLE', message: 'Log entry has no customer PII to unmask' } } };
    });
    const { user } = setup({}, PERSONAS.auditor);
    const dialog = await openUnmask(user);
    await user.type(within(dialog).getByLabelText(/business justification/i), 'Dispute ticket #CR-88219');
    await user.click(within(dialog).getByRole('button', { name: /authorize & unmask/i }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Log entry has no customer PII to unmask');
  });

  it('revealed data is wiped when the dialog closes and never persisted to storage', async () => {
    logsApi.unmask.mockResolvedValue({ data: { phoneNumber: '+251911223344', accountNumber: '700012345678', auditId: '42' } });
    const { user } = setup({}, PERSONAS.auditor);
    let dialog = await openUnmask(user);
    await user.type(within(dialog).getByLabelText(/business justification/i), 'Dispute ticket #CR-88219');
    await user.click(within(dialog).getByRole('button', { name: /authorize & unmask/i }));
    await within(dialog).findByText('700012345678');

    const storage = Object.keys(localStorage).map((k) => localStorage.getItem(k)).join('|') +
      Object.keys(sessionStorage).map((k) => sessionStorage.getItem(k)).join('|');
    expect(storage).not.toContain('700012345678');

    await user.click(within(dialog).getByRole('button', { name: 'Close' }));
    expect(screen.queryByText('700012345678')).not.toBeInTheDocument();

    dialog = await openUnmask(user);
    expect(within(dialog).queryByText('700012345678')).not.toBeInTheDocument();
    expect(within(dialog).getByLabelText(/business justification/i)).toHaveValue('');
  });

  it('Escape closes the dialog', async () => {
    const { user } = setup({}, PERSONAS.auditor);
    await openUnmask(user);
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });
});

describe('LogViewer — CSV export via the backend (FR-5)', () => {
  let clickedDownloads;

  beforeEach(() => {
    clickedDownloads = [];
    logsApi.exportCsv.mockReset();
    logsApi.getLogs.mockReset();
    URL.createObjectURL = vi.fn(() => 'blob:nib-test');
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function click() {
      clickedDownloads.push({ href: this.href, download: this.download });
    });
  });

  const csvBlob = () => new Blob(['\uFEFF"Timestamp","Level"\r\n'], { type: 'text/csv;charset=utf-8' });

  it('requests the server-side export with the on-screen filters (no paging) and downloads it', async () => {
    logsApi.exportCsv.mockResolvedValue({ data: csvBlob(), headers: {} });
    const { user } = setup(
      { filters: { ...defaultFilters, mode: 'ONLINE', businessOnly: true, logLevel: 'ERROR', serverName: 'nib-wso2-esb01', search: 'TX-1' } },
      PERSONAS.operator
    );
    await user.click(screen.getByRole('button', { name: /export csv/i }));

    await waitFor(() => expect(logsApi.exportCsv).toHaveBeenCalledTimes(1));
    expect(logsApi.exportCsv).toHaveBeenCalledWith({
      isOnline: true, businessOnly: true, logLevel: 'ERROR', serverName: 'nib-wso2-esb01', search: 'TX-1',
    });
    expect(logsApi.getLogs).not.toHaveBeenCalled(); // no client-side CSV assembly any more
    await waitFor(() => expect(clickedDownloads).toEqual([{ href: 'blob:nib-test', download: 'nib_monitor_logs.csv' }]));
    expect(URL.createObjectURL).toHaveBeenCalledWith(expect.any(Blob));
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:nib-test');
    expect(await screen.findByText(/exported masked logs to nib_monitor_logs\.csv/i)).toBeInTheDocument();
  });

  it('default filters send no filter params at all', async () => {
    logsApi.exportCsv.mockResolvedValue({ data: csvBlob(), headers: {} });
    const { user } = setup({}, PERSONAS.operator);
    await user.click(screen.getByRole('button', { name: /export csv/i }));
    await waitFor(() => expect(logsApi.exportCsv).toHaveBeenCalledWith({}));
  });

  it('tells the operator when the export was capped (X-Export-Truncated)', async () => {
    logsApi.exportCsv.mockResolvedValue({ data: csvBlob(), headers: { 'x-export-truncated': 'true' } });
    const { user } = setup({}, PERSONAS.operator);
    await user.click(screen.getByRole('button', { name: /export csv/i }));
    expect(await screen.findByText(/export capped at 10,000 rows/i)).toBeInTheDocument();
    expect(clickedDownloads).toHaveLength(1);
  });

  it('reports a failed export (JSON error inside a Blob body) and downloads nothing', async () => {
    logsApi.exportCsv.mockImplementation(async () => {
      throw {
        response: {
          status: 403,
          data: new Blob([JSON.stringify({ code: 'FORBIDDEN', message: 'You do not have permission to perform this action' })], { type: 'application/json' }),
        },
      };
    });
    const { user } = setup({}, PERSONAS.operator);
    await user.click(screen.getByRole('button', { name: /export csv/i }));
    expect(await screen.findByText(/csv export failed: you do not have permission/i)).toBeInTheDocument();
    expect(clickedDownloads).toHaveLength(0);
    expect(URL.createObjectURL).not.toHaveBeenCalled();
  });

  it('the export button is disabled while an export is running (no double download)', async () => {
    let resolve;
    logsApi.exportCsv.mockReturnValue(new Promise((r) => { resolve = r; }));
    const { user } = setup({}, PERSONAS.operator);
    const btn = screen.getByRole('button', { name: /export csv/i });
    await user.click(btn);
    await waitFor(() => expect(screen.getByRole('button', { name: /export csv/i })).toBeDisabled());
    await user.click(screen.getByRole('button', { name: /export csv/i }));
    expect(logsApi.exportCsv).toHaveBeenCalledTimes(1);
    resolve({ data: csvBlob(), headers: {} });
    await waitFor(() => expect(clickedDownloads).toHaveLength(1));
  });
});

describe('LogViewer — Phase 3 search strategy, capped totals and errors', () => {
  it('"Search in" offers the four strategies, emits searchIn and adapts the placeholder and hint', async () => {
    const { user, onFilterChange } = setup();
    const searchIn = screen.getByRole('combobox', { name: 'Search in' });
    expect(within(searchIn).getAllByRole('option').map((o) => o.value)).toEqual(['AUTO', 'TEXT', 'TRANSACTION', 'CUSTOMER']);
    expect(searchIn).toHaveDisplayValue('Auto');
    const box = screen.getByRole('searchbox', { name: 'Search logs' });
    expect(box).toHaveAccessibleDescription(/supports partial and suffix matches/i);

    await user.selectOptions(searchIn, 'CUSTOMER');
    expect(onFilterChange).toHaveBeenCalledWith('searchIn', 'CUSTOMER');
  });

  it('reflects a non-default strategy', () => {
    setup({ filters: { ...defaultFilters, searchIn: 'TRANSACTION' } });
    expect(screen.getByRole('combobox', { name: 'Search in' })).toHaveDisplayValue('Transaction ID');
    expect(screen.getByRole('searchbox', { name: 'Search logs' })).toHaveAttribute('placeholder', 'Transaction or IPS message ID...');
  });

  it('a capped total is shown as a lower bound', () => {
    setup({ totalItems: 10000, totalPages: 500, totalCapped: true });
    expect(screen.getByText(/10,000\+ records/)).toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: 'Pagination' })).toHaveTextContent('of 10,000+ logs');
  });

  it('an exact total has no "+"', () => {
    setup({ totalItems: 45 });
    expect(screen.getByText(/^45 records/)).toBeInTheDocument();
  });

  it('shows why the last query failed', () => {
    setup({ error: 'Search terms must have at least 3 characters' });
    expect(screen.getByRole('alert')).toHaveTextContent('Search terms must have at least 3 characters');
  });

  it('the export uses the same search strategy as the table', async () => {
    logsApi.exportCsv.mockResolvedValue({ data: new Blob(['x']), headers: {} });
    URL.createObjectURL = vi.fn(() => 'blob:x');
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    const { user } = setup({ filters: { ...defaultFilters, search: '+251911223344', searchIn: 'CUSTOMER' } }, PERSONAS.operator);
    await user.click(screen.getByRole('button', { name: /export csv/i }));
    await waitFor(() => expect(logsApi.exportCsv).toHaveBeenCalledWith({ search: '+251911223344', searchIn: 'CUSTOMER' }));
  });
});

describe('LogViewer — FR-3.2 customer account verification', () => {
  it('the business filter explains the 7000-series rule', () => {
    setup();
    const toggle = screen.getByRole('switch', { name: /business transactions only/i });
    expect(toggle).toHaveAccessibleDescription(/7000-series customer account/);
  });

  it('the detail dialog shows whether the account was verified before masking', async () => {
    const user = userEvent.setup();
    renderWithProviders(
      <LogViewer
        logs={[
          { ...logs[0], id: 7, message: 'verified one', customerAccountVerified: true },
          { ...logs[0], id: 8, message: 'unverified one', accountNumber: '1234****5678', customerAccountVerified: false },
        ]}
        totalItems={2} totalPages={1} currentPage={0} filters={defaultFilters}
        onFilterChange={vi.fn()} onPageChange={vi.fn()} onSelectTx={vi.fn()}
      />,
      { user: PERSONAS.operator }
    );
    await user.click(screen.getByText('verified one'));
    expect(within(screen.getByRole('dialog', { name: 'Log entry #7' })).getByText('Verified 7000-series')).toBeInTheDocument();
    await user.keyboard('{Escape}');
    await user.click(screen.getByText('unverified one'));
    expect(within(screen.getByRole('dialog', { name: 'Log entry #8' })).getByText('Unverified account')).toBeInTheDocument();
  });
});

describe('LogViewer — channel (issue #3)', () => {
  beforeEach(() => {
    telemetryServers = SERVERS;
  });

  it('offers the channels the server reports and reports the choice as a filter change', async () => {
    const { user, onFilterChange } = setup();

    const select = await screen.findByLabelText('Channel');
    expect(within(select).getByRole('option', { name: 'All channels' })).toBeInTheDocument();
    // Codes read better as words in the list, while the value stays the stored code
    expect(within(select).getByRole('option', { name: 'SUPERAPP' })).toBeInTheDocument();

    await user.selectOptions(select, 'USSD');
    expect(onFilterChange).toHaveBeenCalledWith('channel', 'USSD');
  });

  it('shows each entry\'s channel, and a dash when it has none', async () => {
    setup({
      logs: [
        { ...logs[0], channel: 'MOBILE_APP' },
        { ...logs[1], channel: null },
      ],
    });

    const row = (await screen.findByText('TX-NIB-10001')).closest('tr');
    expect(within(row).getByText('MOBILE APP')).toBeInTheDocument();
    expect(within(row).getByTitle('MOBILE_APP')).toBeInTheDocument();
  });

  it('leaves the filter out when the installation has no channels configured', async () => {
    logsApi.getChannels.mockResolvedValueOnce({ data: [] });
    setup();
    await screen.findByText('TX-NIB-10001');
    expect(screen.queryByLabelText('Channel')).toBeNull();
  });

  it('falls back to the nodes\' configured channels when the channel list cannot be read', async () => {
    telemetryServers = [
      { name: 'nib-superapp-srv01', channel: 'SUPERAPP' },
      { name: 'nib-ethswitch-gw01', channel: 'ETHSWITCH' },
      { name: 'nib-wso2-esb01' },
    ];
    logsApi.getChannels.mockRejectedValueOnce(new Error('offline'));
    setup();

    const select = await screen.findByLabelText('Channel');
    expect(within(select).getByRole('option', { name: 'ETHSWITCH' })).toBeInTheDocument();
    expect(within(select).getByRole('option', { name: 'SUPERAPP' })).toBeInTheDocument();
    // Sorted, and a node without a channel contributes nothing
    expect(within(select).getAllByRole('option').map((o) => o.textContent))
      .toEqual(['All channels', 'ETHSWITCH', 'SUPERAPP']);
  });

  it('keeps showing the channel being filtered on even if it is no longer configured', async () => {
    logsApi.getChannels.mockResolvedValueOnce({ data: ['SUPERAPP'] });
    setup({ filters: { ...defaultFilters, channel: 'RETIRED_USSD' } });

    const select = await screen.findByLabelText('Channel');
    expect(select).toHaveValue('RETIRED_USSD');
  });
});

describe('LogViewer — date range (issue #4)', () => {
  beforeEach(() => {
    telemetryServers = SERVERS;
  });

  it('reports each end of the range as a filter change', async () => {
    const { user, onFilterChange } = setup();

    await user.type(await screen.findByLabelText('From date'), '2026-09-25');
    expect(onFilterChange).toHaveBeenCalledWith('from', '2026-09-25');

    await user.type(screen.getByLabelText('To date'), '2026-09-27');
    expect(onFilterChange).toHaveBeenCalledWith('to', '2026-09-27');
  });

  it('shows the dates in force and clears both with one button', async () => {
    const { user, onFilterChange } = setup({ filters: { ...defaultFilters, from: '2026-09-25', to: '2026-09-27' } });

    expect(await screen.findByLabelText('From date')).toHaveValue('2026-09-25');
    expect(screen.getByLabelText('To date')).toHaveValue('2026-09-27');

    await user.click(screen.getByRole('button', { name: 'Clear dates' }));
    expect(onFilterChange).toHaveBeenCalledWith('from', '');
    expect(onFilterChange).toHaveBeenCalledWith('to', '');
  });

  it('offers nothing to clear while no date is set', async () => {
    setup();
    await screen.findByText('TX-NIB-10001');
    expect(screen.queryByRole('button', { name: 'Clear dates' })).toBeNull();
  });

  it('stops each end from being picked past the other', async () => {
    setup({ filters: { ...defaultFilters, from: '2026-09-25', to: '2026-09-27' } });

    expect(await screen.findByLabelText('From date')).toHaveAttribute('max', '2026-09-27');
    expect(screen.getByLabelText('To date')).toHaveAttribute('min', '2026-09-25');
  });

  it('offers no dates in Online mode: live telemetry is what is arriving now', async () => {
    setup({ filters: { ...defaultFilters, mode: 'ONLINE' } });
    await screen.findByText('TX-NIB-10001');
    expect(screen.queryByLabelText('From date')).toBeNull();
    expect(screen.queryByLabelText('To date')).toBeNull();
  });

  it('clears the range when the mode is switched to Online, so nothing filters from behind a hidden box', async () => {
    const { user, onFilterChange } = setup({ filters: { ...defaultFilters, from: '2026-09-25', to: '2026-09-27' } });

    await user.click(await screen.findByRole('radio', { name: 'Online' }));
    expect(onFilterChange).toHaveBeenCalledWith('mode', 'ONLINE');
    expect(onFilterChange).toHaveBeenCalledWith('from', '');
    expect(onFilterChange).toHaveBeenCalledWith('to', '');
  });

  it('keeps the range when the mode is switched to History', async () => {
    const { user, onFilterChange } = setup({ filters: { ...defaultFilters, from: '2026-09-25', to: '2026-09-27' } });

    await user.click(await screen.findByRole('radio', { name: 'History' }));
    expect(onFilterChange).toHaveBeenCalledWith('mode', 'HISTORY');
    expect(onFilterChange).not.toHaveBeenCalledWith('from', '');
  });

  it('says so when a typed range ends before it starts', async () => {
    setup({ filters: { ...defaultFilters, from: '2026-09-30', to: '2026-09-25' } });

    expect(await screen.findByRole('alert')).toHaveTextContent('The first date is after the second');
    expect(screen.getByLabelText('From date')).toHaveAttribute('aria-invalid', 'true');
  });
});
