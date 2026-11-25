import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import IncidentsPage from './IncidentsPage';
import { incidentsApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';
import { parseNotes, transitionsFor } from '../components/incidents/incidentModel';

const telemetry = vi.hoisted(() => ({ value: null }));
const workspace = vi.hoisted(() => ({ openTrace: vi.fn() }));

vi.mock('../state/TelemetryProvider', () => ({
  POLL_INTERVAL_MS: 4000,
  useTelemetry: () => telemetry.value,
  useVisiblePolling: () => {},
}));
vi.mock('../layout/AppLayout', () => ({ useWorkspace: () => workspace }));
vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  incidentsApi: {
    getIncidents: vi.fn(),
    getSummary: vi.fn(),
    getIncident: vi.fn(),
    createIncident: vi.fn(),
    updateStatus: vi.fn(),
    assignIncident: vi.fn(),
    appendNote: vi.fn(),
    getAssignees: vi.fn(),
  },
}));

const SERVERS = [{ name: 'nib-superapp-srv01' }, { name: 'nib-wso2-esb01' }];

const incident = (over = {}) => ({
  id: 7,
  title: 'EthSwitch socket timeouts',
  serverName: 'nib-ethswitch-gw01',
  serviceName: 'IpsGateway',
  severity: 'CRITICAL',
  status: 'OPEN',
  summary: 'Instant transfers timing out',
  occurrenceCount: 1,
  alertId: 11,
  transactionId: 'TX-NIB-10004',
  investigationNotes: '[2026-11-07 09:00:00 - emeliya] Escalated from Alert #11\n[2026-11-07 09:05:12 - tiruwork] Switch vendor contacted',
  assignedTo: null,
  createdAt: '2026-11-07T09:00:00',
  updatedAt: '2026-11-07T09:05:12',
  ...over,
});

const detailOf = (inc, extra = {}) => ({
  data: {
    incident: inc,
    relatedAlert: { id: 11, title: '[CRITICAL Alert] IpsGateway', severity: 'CRITICAL', createdAt: '2026-11-07T08:59:00' },
    relatedTransaction: { transactionId: 'TX-NIB-10004', status: 'FAILED', hopCount: 2, totalLatencyMs: 5200 },
    relatedLogs: [{ id: 1, timestamp: '2026-11-07T08:59:00', logLevel: 'ERROR', serverName: 'nib-ethswitch-gw01', message: 'Socket timeout' }],
    ...extra,
  },
});

const listOf = (incidents, extra = {}) => ({ data: { incidents, currentPage: 0, totalItems: incidents.length, totalPages: 1, ...extra } });
const BASE = { page: 0, size: 15 };

function LocationProbe() {
  const location = useLocation();
  return <output data-testid="location">{location.pathname + location.search}</output>;
}

function render(path = '/incidents', persona = PERSONAS.operator) {
  return renderWithProviders(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/incidents" element={<><IncidentsPage /><LocationProbe /></>} />
      </Routes>
    </MemoryRouter>,
    { user: persona }
  );
}

beforeEach(() => {
  telemetry.value = { servers: SERVERS, refreshAll: vi.fn(), version: 0 };
  workspace.openTrace.mockReset();
  for (const fn of Object.values(incidentsApi)) fn.mockReset();
  incidentsApi.getIncidents.mockResolvedValue(listOf([incident(), incident({ id: 8, title: 'T24 posting failures', severity: 'HIGH', status: 'INVESTIGATING', assignedTo: 'emeliya' })]));
  incidentsApi.getSummary.mockResolvedValue({ data: { open: 3, investigating: 2, resolved: 5, closed: 9, critical: 1, high: 4 } });
  incidentsApi.getIncident.mockResolvedValue(detailOf(incident()));
  incidentsApi.getAssignees.mockResolvedValue({ data: [{ username: 'emeliya', fullName: 'Emeliya Abraham' }, { username: 'tiruwork', fullName: 'Tiruwork' }] });
  incidentsApi.updateStatus.mockResolvedValue({ data: {} });
  incidentsApi.assignIncident.mockResolvedValue({ data: {} });
  incidentsApi.appendNote.mockResolvedValue({ data: {} });
});

const sheet = () => screen.findByRole('dialog', { name: 'Incident #7' });

describe('IncidentsPage — list', () => {
  it('loads page 0 (size 15), shows summary cards and incident rows', async () => {
    render();
    expect(await screen.findByText('EthSwitch socket timeouts')).toBeInTheDocument();
    expect(incidentsApi.getIncidents).toHaveBeenCalledWith(BASE);
    expect(screen.getByText('T24 posting failures')).toBeInTheDocument();
    expect(screen.getByText('@emeliya')).toBeInTheDocument();
    expect(screen.getAllByText('Unassigned').length).toBeGreaterThan(0);
    expect(within(screen.getByTestId('incidents-open')).getByText('3')).toBeInTheDocument();
    expect(within(screen.getByTestId('incidents-resolved')).getByText('9 closed')).toBeInTheDocument();
    expect(within(screen.getByTestId('incidents-critical')).getByText('4 high severity')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 1 })).not.toBeInTheDocument();
  });

  it('each filter is forwarded and ALL is never sent', async () => {
    const user = userEvent.setup();
    render();
    await screen.findByText('EthSwitch socket timeouts');
    await user.selectOptions(screen.getByRole('combobox', { name: 'Status' }), 'RESOLVED');
    await waitFor(() => expect(incidentsApi.getIncidents).toHaveBeenLastCalledWith({ ...BASE, status: 'RESOLVED' }));
    await user.selectOptions(screen.getByRole('combobox', { name: 'Severity' }), 'CRITICAL');
    await waitFor(() => expect(incidentsApi.getIncidents).toHaveBeenLastCalledWith({ ...BASE, status: 'RESOLVED', severity: 'CRITICAL' }));
    await user.selectOptions(screen.getByRole('combobox', { name: 'Server' }), 'nib-wso2-esb01');
    await user.type(screen.getByRole('searchbox', { name: 'Search incidents' }), '  timeout {enter}');
    await waitFor(() => expect(incidentsApi.getIncidents).toHaveBeenLastCalledWith({
      ...BASE, status: 'RESOLVED', severity: 'CRITICAL', server: 'nib-wso2-esb01', search: 'timeout',
    }));
    await user.selectOptions(screen.getByRole('combobox', { name: 'Status' }), 'ALL');
    await waitFor(() => expect(incidentsApi.getIncidents.mock.calls.at(-1)[0]).not.toHaveProperty('status'));
  });

  it('changing a filter returns to the first page', async () => {
    incidentsApi.getIncidents.mockResolvedValue(listOf([incident()], { totalPages: 3, totalItems: 40 }));
    const user = userEvent.setup();
    render();
    await screen.findByText('EthSwitch socket timeouts');
    await user.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(incidentsApi.getIncidents).toHaveBeenLastCalledWith({ ...BASE, page: 1 }));
    await user.selectOptions(screen.getByRole('combobox', { name: 'Severity' }), 'HIGH');
    await waitFor(() => expect(incidentsApi.getIncidents).toHaveBeenLastCalledWith({ ...BASE, page: 0, severity: 'HIGH' }));
  });

  it('shows the empty state', async () => {
    incidentsApi.getIncidents.mockResolvedValue(listOf([]));
    render();
    expect(await screen.findByText('No incidents match these filters')).toBeInTheDocument();
  });

  it('clicking an incident opens its sheet and records ?open= in the URL', async () => {
    const user = userEvent.setup();
    render();
    await user.click(await screen.findByRole('button', { name: 'Open incident #7' }));
    expect(await sheet()).toBeInTheDocument();
    expect(incidentsApi.getIncident).toHaveBeenCalledWith(7);
    expect(screen.getByTestId('location')).toHaveTextContent('/incidents?open=7');
    await user.click(screen.getAllByRole('button', { name: 'Close' }).at(-1));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/incidents$/);
  });

  it('a failure to load the incident is reported with Retry, not as "not found"', async () => {
    incidentsApi.getIncident.mockReset()
      .mockRejectedValueOnce({ response: { status: 503, data: { message: 'Database unavailable' } } })
      .mockResolvedValueOnce(detailOf(incident()));
    const user = userEvent.setup();
    render('/incidents?open=7');
    expect(await screen.findByText('Incident could not be loaded')).toBeInTheDocument();
    expect(screen.queryByText('Incident not found')).toBeNull();
    await user.click(screen.getByRole('button', { name: /retry/i }));
    await waitFor(() => expect(incidentsApi.getIncident).toHaveBeenCalledTimes(2));
    expect(screen.queryByText('Incident could not be loaded')).toBeNull();
  });

  it('summary counts that cannot be loaded are shown as unavailable, not zero', async () => {
    incidentsApi.getSummary.mockRejectedValue({ response: { status: 500, data: {} } });
    render();
    expect(await screen.findAllByText('Counts unavailable')).toHaveLength(4);
    expect(within(screen.getByTestId('incidents-open')).getByText('—')).toBeInTheDocument();
  });

  it('a ?open= deep link (e.g. from an escalated alert) opens that incident', async () => {
    render('/incidents?open=7');
    const dialog = await sheet();
    expect(await within(dialog).findByText('Instant transfers timing out')).toBeInTheDocument();
  });
});

describe('IncidentsPage — detail sheet', () => {
  it('shows facts, parsed notes, source alert, transaction and related logs', async () => {
    const user = userEvent.setup();
    render('/incidents?open=7');
    const dialog = await sheet();
    await within(dialog).findByText('Instant transfers timing out');
    const notes = within(dialog).getByRole('list', { name: 'Investigation notes' });
    expect(within(notes).getByText('tiruwork')).toBeInTheDocument();
    expect(within(notes).getByText('Switch vendor contacted')).toBeInTheDocument();
    expect(within(dialog).getByText('[CRITICAL Alert] IpsGateway')).toBeInTheDocument();
    expect(within(dialog).getByText('Socket timeout')).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: 'Open trace TX-NIB-10004' }));
    expect(workspace.openTrace).toHaveBeenCalledWith('TX-NIB-10004');
  });

  it('OPEN -> Start investigation calls updateStatus(INVESTIGATING) and refreshes', async () => {
    const user = userEvent.setup();
    render('/incidents?open=7');
    const dialog = await sheet();
    await user.click(await within(dialog).findByRole('button', { name: 'Start investigation' }));
    expect(incidentsApi.updateStatus).toHaveBeenCalledWith(7, 'INVESTIGATING');
    await waitFor(() => expect(incidentsApi.getIncident).toHaveBeenCalledTimes(2));
    expect(telemetry.value.refreshAll).toHaveBeenCalled();
    expect(within(dialog).queryByRole('button', { name: 'Close incident' })).toBeNull();
  });

  it('RESOLVED offers Close incident and Reopen', async () => {
    incidentsApi.getIncident.mockResolvedValue(detailOf(incident({ status: 'RESOLVED', resolvedBy: 'emeliya', resolvedAt: '2026-11-07T10:00:00' })));
    const user = userEvent.setup();
    render('/incidents?open=7');
    const dialog = await sheet();
    expect(await within(dialog).findByRole('button', { name: 'Close incident' })).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: 'Reopen' }));
    expect(incidentsApi.updateStatus).toHaveBeenCalledWith(7, 'OPEN');
    expect(within(dialog).getByText('Resolved by').nextElementSibling).toHaveTextContent('emeliya');
  });

  it('CLOSED is read-only: no workflow, no assignment, no new notes', async () => {
    incidentsApi.getIncident.mockResolvedValue(detailOf(incident({ status: 'CLOSED' })));
    render('/incidents?open=7');
    const dialog = await sheet();
    expect(await within(dialog).findByText('Closed incidents are read-only.')).toBeInTheDocument();
    for (const name of ['Start investigation', 'Mark resolved', 'Close incident', 'Reopen', 'Add note']) {
      expect(within(dialog).queryByRole('button', { name })).toBeNull();
    }
    expect(within(dialog).queryByRole('combobox', { name: 'Assignee' })).toBeNull();
  });

  it('assignment uses the assignee list and can be cleared', async () => {
    const user = userEvent.setup();
    render('/incidents?open=7');
    const dialog = await sheet();
    const assignee = await within(dialog).findByRole('combobox', { name: 'Assignee' });
    await waitFor(() => expect(within(assignee).getByRole('option', { name: 'Emeliya Abraham (@emeliya)' })).toBeInTheDocument());
    await user.selectOptions(assignee, 'emeliya');
    expect(incidentsApi.assignIncident).toHaveBeenCalledWith(7, 'emeliya');

    incidentsApi.getIncident.mockResolvedValue(detailOf(incident({ assignedTo: 'emeliya' })));
    await waitFor(() => expect(within(dialog).getByRole('combobox', { name: 'Assignee' })).toBeEnabled());
    await user.selectOptions(within(dialog).getByRole('combobox', { name: 'Assignee' }), '');
    expect(incidentsApi.assignIncident).toHaveBeenLastCalledWith(7, null);
  });

  it('notes: whitespace cannot be submitted; a valid note is trimmed and appended', async () => {
    const user = userEvent.setup();
    render('/incidents?open=7');
    const dialog = await sheet();
    const box = await within(dialog).findByRole('textbox', { name: 'Add note' });
    const add = within(dialog).getByRole('button', { name: 'Add note' });
    await user.type(box, '    ');
    expect(add).toBeDisabled();
    await user.clear(box);
    await user.type(box, '  ESB worker pool restarted  ');
    expect(add).toBeEnabled();
    await user.click(add);
    expect(incidentsApi.appendNote).toHaveBeenCalledWith(7, 'ESB worker pool restarted');
    await waitFor(() => expect(box).toHaveValue(''));
  });

  it('notes over 2000 characters are rejected client-side', async () => {
    const user = userEvent.setup();
    render('/incidents?open=7');
    const dialog = await sheet();
    const box = await within(dialog).findByRole('textbox', { name: 'Add note' });
    await user.click(box);
    await user.paste('x'.repeat(2001));
    expect(within(dialog).getByText('Notes are limited to 2000 characters.')).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Add note' })).toBeDisabled();
  });

  it('a 409 from the workflow is shown and the incident is reloaded', async () => {
    incidentsApi.updateStatus.mockImplementation(async () => {
      throw { response: { status: 409, data: { code: 'CONFLICT', message: 'Closed incidents cannot change status' } } };
    });
    const user = userEvent.setup();
    render('/incidents?open=7');
    const dialog = await sheet();
    await user.click(await within(dialog).findByRole('button', { name: 'Start investigation' }));
    expect(await screen.findByText('Closed incidents cannot change status')).toBeInTheDocument();
    await waitFor(() => expect(incidentsApi.getIncident).toHaveBeenCalledTimes(2));
  });

  it('an unknown incident shows a not-found state', async () => {
    incidentsApi.getIncident.mockImplementation(async () => {
      throw { response: { status: 404, data: { message: 'Incident not found' } } };
    });
    render('/incidents?open=7');
    const dialog = await sheet();
    expect(await within(dialog).findByText('Incident not found')).toBeInTheDocument();
  });
});

describe('IncidentsPage — new incident', () => {
  it('requires a summary, sends the form and opens the created incident', async () => {
    incidentsApi.createIncident.mockResolvedValue({ data: { id: 7 } });
    const user = userEvent.setup();
    render();
    await screen.findByText('EthSwitch socket timeouts');
    await user.click(screen.getByRole('button', { name: 'New incident' }));
    const dialog = screen.getByRole('dialog', { name: 'New incident' });
    const create = within(dialog).getByRole('button', { name: 'Create incident' });
    expect(create).toBeDisabled();

    await user.type(within(dialog).getByLabelText('Title'), 'ESB queue backlog');
    await user.selectOptions(within(dialog).getByLabelText(/^Server/), 'nib-wso2-esb01');
    await user.selectOptions(within(dialog).getByLabelText(/^Severity/), 'MEDIUM');
    await user.type(within(dialog).getByLabelText(/^Summary/), 'Queue depth above 10k');
    await user.type(within(dialog).getByLabelText('Transaction ID'), 'TX-NIB-1');
    await user.click(create);

    expect(incidentsApi.createIncident).toHaveBeenCalledWith({
      title: 'ESB queue backlog', serverName: 'nib-wso2-esb01', severity: 'MEDIUM', summary: 'Queue depth above 10k', transactionId: 'TX-NIB-1',
    });
    expect(await screen.findByText('Incident #7 created.')).toBeInTheDocument();
    expect(await sheet()).toBeInTheDocument();
    expect(screen.getByTestId('location')).toHaveTextContent('/incidents?open=7');
  });

  it('rejects malformed transaction ids before calling the API', async () => {
    const user = userEvent.setup();
    render();
    await screen.findByText('EthSwitch socket timeouts');
    await user.click(screen.getByRole('button', { name: 'New incident' }));
    const dialog = screen.getByRole('dialog', { name: 'New incident' });
    await user.type(within(dialog).getByLabelText(/^Summary/), 'Something broke');
    await user.type(within(dialog).getByLabelText('Transaction ID'), 'TX 1; DROP');
    expect(within(dialog).getByText(/letters, digits/)).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Create incident' })).toBeDisabled();
  });

  it('users without ALERTS_MANAGE cannot create incidents', async () => {
    render('/incidents', PERSONAS.support);
    await screen.findByText('EthSwitch socket timeouts');
    expect(screen.queryByRole('button', { name: 'New incident' })).toBeNull();
  });
});

describe('incident model', () => {
  it('workflow transitions follow the contract (CLOSED is terminal)', () => {
    expect(transitionsFor('OPEN').map((t) => t.to)).toEqual(['INVESTIGATING']);
    expect(transitionsFor('INVESTIGATING').map((t) => t.to)).toEqual(['RESOLVED']);
    expect(transitionsFor('RESOLVED').map((t) => t.to)).toEqual(['CLOSED', 'OPEN']);
    expect(transitionsFor('CLOSED')).toEqual([]);
  });

  it('parses attributed note lines and keeps free-form lines', () => {
    expect(parseNotes('[2026-11-07 09:00:00 - emeliya] First\ncontinued\nplain')).toEqual([
      { at: '2026-11-07 09:00:00', author: 'emeliya', text: 'First\ncontinued\nplain' },
    ]);
    expect(parseNotes('legacy note')).toEqual([{ at: null, author: null, text: 'legacy note', raw: true }]);
    expect(parseNotes(null)).toEqual([]);
  });
});
