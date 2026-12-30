import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import axe from 'axe-core';
import App from '../App';
import { authApi } from '../api/client';
import { PERSONAS, storeSession } from './utils';

/**
 * Automated WCAG checks (axe-core) on the login page and every page of the console, rendered with realistic data.
 * Colour contrast is verified on the design tokens instead (contrast.test.js): jsdom has no layout or computed colours.
 */
vi.mock('../api/client', async (importOriginal) => {
  const ok = (data) => vi.fn().mockResolvedValue({ data });
  const series = { range: '24h', bucket: 'HOUR', points: [] };
  const log = { id: 1, timestamp: '2026-10-01T10:15:30', logLevel: 'ERROR', serverName: 'nib-superapp-srv01', serviceName: 'Svc',
    transactionId: 'FT26274ABC12', accountNumber: '7000****5678', phoneNumber: '+2519****3344', message: 'Customer transfer failed', isOnline: true };
  const trace = { id: 1, transactionId: 'FT26274ABC12', status: 'TIMED_OUT', amount: 10, currency: 'ETB', startTime: '2026-10-01T10:15:30',
    hopCount: 1, totalLatencyMs: null, responseCode: 'PDNG', hops: [{ id: 1, hopOrder: 1, serverName: 'nib-superapp-srv01', serviceName: 'Svc', status: 'SUCCESS' }] };
  const job = { id: 7, source: 'WATCHER', fileName: 'app.log', serverName: 'nib-superapp-srv01', status: 'FAILED', reasonCode: 'DATABASE_UNAVAILABLE',
    errorMessage: 'Database unavailable', ingestedCount: 1, filteredCount: 0, skippedCount: 0, retryable: true, createdAt: '2026-11-25T08:00:00' };
  return {
    ...(await importOriginal()),
    logsApi: {
      getLogs: ok({ logs: [log], currentPage: 0, totalPages: 1, totalItems: 1 }),
      getStats: ok({ totalLogs: 1, infoCount: 0, warnCount: 0, errorCount: 1, criticalCount: 0, activeAlerts: 1 }),
      getTimeseries: ok(series), simulateLiveLog: ok({}), uploadLogFile: ok({}), unmask: ok({}),
      getChannels: ok(['SUPERAPP', 'USSD']),
    },
    serversApi: {
      getServers: ok([{ name: 'nib-superapp-srv01', displayName: 'SuperApp', ipAddress: '10.10.10.21', status: 'ONLINE', logFormat: 'PIPE_DELIMITED', totalLogCount: 1, errorLogCount: 1 }]),
      updateStatus: ok({}),
    },
    alertsApi: {
      getAlerts: ok({ alerts: [{ id: 3, title: '[HIGH Alert] Svc on nib-superapp-srv01', description: 'failed', severity: 'HIGH', serverName: 'nib-superapp-srv01',
        serviceName: 'Svc', acknowledged: false, createdAt: '2026-10-01T10:15:31', ruleKey: 'LOG:nib-superapp-srv01:Svc:ERROR' }], totalItems: 1, totalPages: 1, unacknowledgedCount: 1 }),
      acknowledge: ok({}), dispatchEmail: ok({}),
    },
    transactionsApi: {
      getStats: ok({ totalTransactions: 1, successCount: 0, failedCount: 0, timedOutCount: 1, inProgressCount: 0, averageLatencyMs: null, activeHops: 1 }),
      getTimeseries: ok(series), getTransactions: ok({ transactions: [trace], currentPage: 0, totalPages: 1, totalItems: 1 }),
      getTrace: ok(trace), getCorrelatedLogs: ok([log]),
    },
    usersApi: { getUsers: ok([{ id: 1, username: 'emeliya', fullName: 'Emeliya Abraham', email: 'e@nibbank.et', enabled: true, roles: ['ROLE_OPERATOR'] }]), resetPassword: ok({}) },
    rolesApi: { getRoles: ok([{ id: 1, name: 'ROLE_OPERATOR', description: 'Operations', permissions: ['LOGS_VIEW'] }]), getPermissions: ok([{ name: 'LOGS_VIEW', description: 'View logs' }]) },
    incidentsApi: {
      createIncident: ok({}),
      getIncidents: ok({ incidents: [{ id: 5, title: 'ESB mediation faults', severity: 'HIGH', status: 'OPEN', serverName: 'nib-wso2-esb01' }], currentPage: 0, totalItems: 1, totalPages: 1 }),
      getSummary: ok({ open: 1, investigating: 0, resolved: 0, closed: 0, critical: 0, high: 1 }),
      getIncident: ok({ incident: { id: 5, title: 'ESB mediation faults', severity: 'HIGH', status: 'OPEN' }, relatedLogs: [] }),
      getAssignees: ok([]),
    },
    auditApi: { getPiiAudit: ok({ auditLogs: [{ id: 1, operatorUsername: 'hilwa', action: 'UNMASK_CUSTOMER_PII', recordId: 1, justification: 'Dispute CR-1', timestamp: '2026-11-07T09:00:00' }], currentPage: 0, totalItems: 1, totalPages: 1 }) },
    ingestionApi: {
      listJobs: ok({ jobs: [job], currentPage: 0, totalItems: 1, totalPages: 1 }), getJob: ok(job), retryJob: ok({}),
      getStatus: ok({ watcher: { lastScanAt: '2026-11-25T08:00:00Z' }, workers: { total: 3, busy: 0, available: true },
        disks: [{ name: 'incoming', freeBytes: 1e10, low: false }], unrouted: { waitingFiles: 0, rejected24h: 0 },
        nodes: [{ name: 'nib-superapp-srv01', waitingFiles: 0, queued: 0, running: 0, retrying: 0, completed24h: 1, failed24h: 1, rejected24h: 0, duplicates24h: 0, silent: false }] }),
    },
    settingsApi: {
      // One everyday parameter, one commissioning value and one the administrator has put away, so the checks
      // cover each of the page's three views.
      getSettings: ok({ total: 3, hidden: ['alerts.rules.window-seconds'], groups: [{ id: 'ALERT_RULES', label: 'Alert rules', description: 'Thresholds for the scheduled rules.',
        settings: [
          { key: 'alerts.rules.burst-threshold', label: 'Error burst threshold', description: 'Errors per node before an alert.',
            type: 'INTEGER', value: '5', defaultValue: '5', min: 1, max: 10000, unit: 'entries', common: true, hidden: false, updatedAt: null, updatedBy: null },
          { key: 'alerts.rules.enabled', label: 'Evaluate alert rules', description: 'Run the scheduled rules.',
            type: 'BOOLEAN', value: 'true', defaultValue: 'true', min: null, max: null, unit: null, common: true, hidden: false, updatedAt: null, updatedBy: null },
          { key: 'alerts.rules.window-seconds', label: 'Error burst window', description: 'The period the threshold is counted over.',
            type: 'INTEGER', value: '60', defaultValue: '60', min: 10, max: 3600, unit: 'seconds', common: false, hidden: true, updatedAt: null, updatedBy: null }] }] }),
      updateSettings: ok({}), resetSettings: ok({}), updateHidden: ok({}),
    },
    adminApi: { getRetention: ok({ enabled: true, logsDays: 180, tracesDays: 180, alertsDays: 365, archiveDays: 30, schedule: '0 30 2 * * *', neverPurged: ['pii_audit_logs'], archivesNeverPurged: ['failed/'], lastRun: null }), runRetention: ok({}) },
    chatApi: { query: ok({ reply: '' }) },
    authApi: { login: vi.fn(), getMe: vi.fn(), changePassword: vi.fn(), logout: vi.fn().mockResolvedValue({}) },
  };
});

async function violations() {
  const results = await axe.run(document.body, { rules: { 'color-contrast': { enabled: false } }, resultTypes: ['violations'] });
  return results.violations.map((v) => `${v.id}: ${v.help} — ${v.nodes.map((n) => n.target.join(' ')).slice(0, 3).join(' | ')}`);
}

function visit(path, persona) {
  localStorage.clear();
  if (persona) storeSession(persona);
  window.history.pushState({}, '', path);
  return render(<App />);
}

beforeEach(() => {
  authApi.getMe.mockReset().mockResolvedValue({ data: {} });
});

describe('accessibility (axe-core)', () => {
  it('login page', async () => {
    visit('/login');
    await screen.findByPlaceholderText('Enter staff username');
    expect(await violations()).toEqual([]);
  });

  it.each([
    ['/', 'Customer transfer failed'],
    ['/transactions', 'FT26274ABC12'],
    ['/logs', 'Customer transfer failed'],
    ['/servers', 'nib-superapp-srv01'],
    ['/alerts', '[HIGH Alert] Svc on nib-superapp-srv01'],
    ['/incidents', 'ESB mediation faults'],
    ['/ingestion', 'app.log'],
    ['/users', '@emeliya'],
    ['/audit', 'Dispute CR-1'],
    ['/retention', 'Last purge'],
    ['/settings', 'Error burst threshold'],
  ])('%s', async (path, text) => {
    visit(path, PERSONAS.admin);
    expect((await screen.findAllByText(text, {}, { timeout: 4000 })).length).toBeGreaterThan(0);
    expect(await violations()).toEqual([]);
  });

  it('/settings — the Hidden view', async () => {
    const user = userEvent.setup();
    visit('/settings', PERSONAS.admin);
    await user.click(await screen.findByRole('radio', { name: 'Hidden (1)' }));
    expect(await screen.findByRole('button', { name: 'Show' })).toBeInTheDocument();
    expect(await violations()).toEqual([]);
  });

  it('the "No access" page', async () => {
    visit('/users', PERSONAS.support);
    await screen.findByText('No access');
    expect(await violations()).toEqual([]);
  });
});
