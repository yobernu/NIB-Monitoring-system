import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AlertsViewer, { ruleLabel } from './AlertsViewer';
import { alertsApi, incidentsApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  alertsApi: { getAlerts: vi.fn(), acknowledge: vi.fn(), dispatchEmail: vi.fn() },
  incidentsApi: { createIncident: vi.fn() },
}));

// Alerts tab requires ALERTS_MANAGE (operator persona); escalated alerts link into /incidents, so a router is needed
const render = (ui, persona = PERSONAS.operator) => renderWithProviders(<MemoryRouter>{ui}</MemoryRouter>, { user: persona });

const pending = { id: 11, title: '[CRITICAL Alert] IpsGateway on nib-ethswitch-gw01', description: 'Socket timeout', severity: 'CRITICAL', serverName: 'nib-ethswitch-gw01', acknowledged: false, createdAt: '2026-10-01T10:00:03' };
const acked = { id: 12, title: '[HIGH Alert] Mediator on nib-wso2-esb01', description: 'Mediation fault', severity: 'HIGH', serverName: 'nib-wso2-esb01', acknowledged: true, acknowledgedBy: 'emeliya', createdAt: '2026-10-01T10:00:04' };

const pageOf = (alerts, extra = {}) => ({ data: { alerts, currentPage: 0, totalPages: 1, totalItems: alerts.length, unacknowledgedCount: 1, ...extra } });
const base = { page: 0, size: 15, sortBy: 'createdAt', direction: 'desc' };

beforeEach(() => {
  alertsApi.getAlerts.mockReset().mockResolvedValue(pageOf([pending, acked]));
  alertsApi.acknowledge.mockReset().mockResolvedValue({ data: { ...pending, acknowledged: true } });
  alertsApi.dispatchEmail.mockReset();
  incidentsApi.createIncident.mockReset();
});

describe('AlertsViewer (FR-6.2 / FR-6.3)', () => {
  it('fetches page 0 sorted by newest on mount and renders alerts', async () => {
    render(<AlertsViewer />);
    expect(await screen.findByText(pending.title)).toBeInTheDocument();
    expect(screen.getByText(acked.title)).toBeInTheDocument();
    expect(alertsApi.getAlerts).toHaveBeenCalledWith(base);
  });

  it('severity filter sends severity param', async () => {
    const user = userEvent.setup();
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    await user.selectOptions(screen.getByDisplayValue('All Severities'), 'CRITICAL');
    await waitFor(() => expect(alertsApi.getAlerts).toHaveBeenLastCalledWith({ ...base, severity: 'CRITICAL' }));
  });

  it('status filter maps Pending -> acknowledged=false and Acknowledged -> true', async () => {
    const user = userEvent.setup();
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    const status = screen.getByDisplayValue('All Status');
    await user.selectOptions(status, 'PENDING');
    await waitFor(() => expect(alertsApi.getAlerts).toHaveBeenLastCalledWith({ ...base, acknowledged: false }));
    await user.selectOptions(status, 'ACKNOWLEDGED');
    await waitFor(() => expect(alertsApi.getAlerts).toHaveBeenLastCalledWith({ ...base, acknowledged: true }));
  });

  it('search submits a trimmed term', async () => {
    const user = userEvent.setup();
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    await user.type(screen.getByPlaceholderText('Search alerts / server...'), '  ethswitch {enter}');
    await waitFor(() => expect(alertsApi.getAlerts).toHaveBeenLastCalledWith({ ...base, search: 'ethswitch' }));
  });

  it('Acknowledge only shown for pending alerts; acknowledged ones show who', async () => {
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    expect(screen.getAllByRole('button', { name: /^acknowledge$/i })).toHaveLength(1);
    expect(screen.getByText(/acknowledged by emeliya/i)).toBeInTheDocument();
  });

  it('acknowledging calls the API, refreshes the list and notifies the badge', async () => {
    const onAlertUpdated = vi.fn();
    const user = userEvent.setup();
    render(<AlertsViewer onAlertUpdated={onAlertUpdated} />);
    await screen.findByText(pending.title);
    const calls = alertsApi.getAlerts.mock.calls.length;

    await user.click(screen.getByRole('button', { name: /^acknowledge$/i }));

    expect(alertsApi.acknowledge).toHaveBeenCalledWith(11);
    await waitFor(() => expect(alertsApi.getAlerts.mock.calls.length).toBeGreaterThan(calls));
    expect(onAlertUpdated).toHaveBeenCalled();
  });

  it('a failed acknowledge informs the operator and does not notify the badge', async () => {
    alertsApi.acknowledge.mockImplementation(async () => {
      throw { response: { status: 403, data: { code: 'FORBIDDEN', message: 'Access is denied' } } };
    });
    const onAlertUpdated = vi.fn();
    const user = userEvent.setup();
    render(<AlertsViewer onAlertUpdated={onAlertUpdated} />);
    await screen.findByText(pending.title);
    await user.click(screen.getByRole('button', { name: /^acknowledge$/i }));
    expect(await screen.findByText('Failed to acknowledge alert: Access is denied')).toBeInTheDocument();
    expect(onAlertUpdated).not.toHaveBeenCalled();
  });

  it('email dispatch reports success, and an honest failure when the gateway did not send', async () => {
    const user = userEvent.setup();
    alertsApi.dispatchEmail.mockResolvedValueOnce({ data: { dispatched: true, message: 'Email alert dispatched to operations gateway' } });
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    await user.click(screen.getAllByRole('button', { name: /dispatch email/i })[0]);
    expect(await screen.findByText('Email alert dispatched to operations gateway')).toBeInTheDocument();

    alertsApi.dispatchEmail.mockResolvedValueOnce({ data: { dispatched: false, message: 'Email gateway is disabled' } });
    await user.click(screen.getAllByRole('button', { name: /dispatch email/i })[0]);
    const failure = await screen.findByText('Email gateway is disabled');
    expect(failure.closest('[data-variant]')).toHaveAttribute('data-variant', 'error');
  });

  it.each([
    ['support', PERSONAS.support],
    ['auditor', PERSONAS.auditor],
  ])('%s (no ALERTS_MANAGE) sees no acknowledge / escalate / email actions', async (_n, persona) => {
    render(<AlertsViewer />, persona);
    await screen.findByText(pending.title);
    expect(screen.queryByRole('button', { name: /^acknowledge$/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /escalate to incident/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /dispatch email/i })).not.toBeInTheDocument();
  });

  it('server-side pagination: Next requests page 1', async () => {
    alertsApi.getAlerts.mockResolvedValue(pageOf([pending], { totalPages: 4, totalItems: 50 }));
    const user = userEvent.setup();
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    await user.click(screen.getByRole('button', { name: /next/i }));
    await waitFor(() => expect(alertsApi.getAlerts).toHaveBeenLastCalledWith({ ...base, page: 1 }));
  });

  it('shows the empty state', async () => {
    alertsApi.getAlerts.mockResolvedValue(pageOf([]));
    render(<AlertsViewer />);
    expect(await screen.findByText(/no alerts match the selected filters/i)).toBeInTheDocument();
  });

  it('security: alert text from logs is rendered as plain text (XSS)', async () => {
    alertsApi.getAlerts.mockResolvedValue(pageOf([{ ...pending, title: '<img src=x onerror=alert(1)>', description: '<script>bad()</script>' }]));
    const { container } = render(<AlertsViewer />);
    await screen.findByText('<img src=x onerror=alert(1)>');
    expect(container.querySelector('img[src="x"]')).toBeNull();
    expect(container.querySelector('script')).toBeNull();
  });

  it('an escalated alert links to its incident and can no longer be escalated', async () => {
    alertsApi.getAlerts.mockResolvedValue(pageOf([{ ...pending, incidentId: 7, acknowledged: true, acknowledgedBy: 'emeliya' }]));
    render(<AlertsViewer />);
    const link = await screen.findByRole('link', { name: /escalated to incident #7/i });
    expect(link).toHaveAttribute('href', '/incidents?open=7');
    expect(link).toHaveTextContent('Escalated · INC #7');
    expect(screen.queryByRole('button', { name: /escalate to incident/i })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /dispatch email/i })).toBeInTheDocument();
  });

  it('rule-engine alerts show which rule raised them', async () => {
    alertsApi.getAlerts.mockResolvedValue(pageOf([
      { ...pending, id: 21, ruleKey: 'BURST:nib-superapp-srv01' },
      { ...acked, id: 22, ruleKey: 'LATENCY:TX-NIB-1' },
    ]));
    render(<AlertsViewer />);
    expect(await screen.findByText('Error burst')).toBeInTheDocument();
    expect(screen.getByText('High latency')).toBeInTheDocument();
    expect(ruleLabel('NODE_STATUS:nib-t24-core01')).toBe('Node health');
    expect(ruleLabel('SILENCE:x')).toBe('No telemetry');
    expect(ruleLabel(null)).toBeNull();
  });

  it('escalation sends the alert context and reports the new incident number', async () => {
    incidentsApi.createIncident.mockResolvedValue({ data: { id: 42 } });
    const onAlertUpdated = vi.fn();
    const user = userEvent.setup();
    render(<AlertsViewer onAlertUpdated={onAlertUpdated} />);
    await screen.findByText(pending.title);
    await user.click(screen.getAllByRole('button', { name: /escalate to incident/i })[0]);
    expect(incidentsApi.createIncident).toHaveBeenCalledWith(expect.objectContaining({
      alertId: 11, serverName: 'nib-ethswitch-gw01', severity: 'CRITICAL', summary: 'Socket timeout',
    }));
    expect(await screen.findByText('Alert #11 escalated to incident #42.')).toBeInTheDocument();
    expect(onAlertUpdated).toHaveBeenCalled();
  });

  it('a 409 (already escalated) shows the server message and refreshes the list', async () => {
    incidentsApi.createIncident.mockImplementation(async () => {
      throw { response: { status: 409, data: { code: 'CONFLICT', message: 'Alert already escalated to incident #9' } } };
    });
    const user = userEvent.setup();
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    const calls = alertsApi.getAlerts.mock.calls.length;
    await user.click(screen.getAllByRole('button', { name: /escalate to incident/i })[0]);
    const toast = await screen.findByText('Alert already escalated to incident #9');
    expect(toast.closest('[data-variant]')).toHaveAttribute('data-variant', 'error');
    await waitFor(() => expect(alertsApi.getAlerts.mock.calls.length).toBeGreaterThan(calls));
  });

  it('email is only reported as sent when the backend confirms delivery', async () => {
    alertsApi.dispatchEmail.mockResolvedValue({ data: { message: 'Email notifications are disabled on this deployment' } });
    const user = userEvent.setup();
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    await user.click(screen.getAllByRole('button', { name: /dispatch email/i })[0]);
    const msg = await screen.findByText('Email notifications are disabled on this deployment');
    expect(msg.closest('[data-variant]')).toHaveAttribute('data-variant', 'error');
    const status = screen.getByRole('status', { name: 'Notifications' });
    expect(within(status).queryByText(/dispatched/i)).toBeNull();
  });

  it('a slow earlier response never overwrites a newer filter result', async () => {
    let releaseFirst;
    alertsApi.getAlerts.mockReset()
      .mockImplementationOnce(() => new Promise((resolve) => { releaseFirst = () => resolve(pageOf([pending])); }))
      .mockResolvedValueOnce(pageOf([acked]));
    const user = userEvent.setup();
    render(<AlertsViewer />);
    await user.selectOptions(screen.getByDisplayValue('All Severities'), 'HIGH');
    expect(await screen.findByText(acked.title)).toBeInTheDocument();
    releaseFirst();
    await new Promise((r) => setTimeout(r, 0));
    expect(screen.queryByText(pending.title)).toBeNull();
    expect(screen.getByText(acked.title)).toBeInTheDocument();
  });

  it('text typed but not submitted is not sent; submitting applies it to later requests too', async () => {
    const user = userEvent.setup();
    render(<AlertsViewer />);
    await screen.findByText(pending.title);
    await user.type(screen.getByRole('searchbox'), 'timeout');
    await user.selectOptions(screen.getByDisplayValue('All Severities'), 'CRITICAL');
    await waitFor(() => expect(alertsApi.getAlerts).toHaveBeenLastCalledWith({ ...base, severity: 'CRITICAL' }));
    await user.click(screen.getByRole('searchbox'));
    await user.keyboard('{Enter}');
    await waitFor(() => expect(alertsApi.getAlerts).toHaveBeenLastCalledWith({ ...base, severity: 'CRITICAL', search: 'timeout' }));
  });
});
