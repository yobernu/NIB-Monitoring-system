import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import AuditPage, { toAuditParams } from './AuditPage';
import { auditApi } from '../api/client';
import { renderWithProviders, PERSONAS } from '../test/utils';

vi.mock('../state/TelemetryProvider', () => ({
  POLL_INTERVAL_MS: 4000,
  useTelemetry: () => ({ version: 0 }),
  useVisiblePolling: () => {},
}));
vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal()),
  auditApi: { getPiiAudit: vi.fn() },
}));

const row = (over = {}) => ({
  id: 1,
  operatorUsername: 'hilwa',
  action: 'UNMASK_CUSTOMER_PII',
  recordId: 1042,
  resourceType: 'LOG_ENTRY',
  maskedData: 'Phone: +2519****3344, Account: 7000****0207',
  justification: 'Dispute ticket CR-88219',
  clientIp: '10.20.0.15',
  timestamp: '2026-11-07T09:12:44.123',
  ...over,
});

const pageOf = (rows, extra = {}) => ({ data: { auditLogs: rows, currentPage: 0, totalItems: rows.length, totalPages: 1, ...extra } });
const BASE = { page: 0, size: 20 };
const render = () => renderWithProviders(<AuditPage />, { user: PERSONAS.auditor });

beforeEach(() => {
  auditApi.getPiiAudit.mockReset();
  auditApi.getPiiAudit.mockResolvedValue(pageOf([row(), row({ id: 2, operatorUsername: 'tiruwork', recordId: 7, justification: 'Fraud review FR-3' })]));
});

describe('AuditPage (/audit, PII_DECRYPT)', () => {
  it('loads page 0 (size 20) and shows who unmasked what, when and why', async () => {
    render();
    expect(await screen.findByText('@hilwa')).toBeInTheDocument();
    expect(auditApi.getPiiAudit).toHaveBeenCalledWith(BASE);
    expect(screen.getByText('Dispute ticket CR-88219')).toBeInTheDocument();
    expect(screen.getAllByText('Unmask customer PII').length).toBe(2);
    expect(screen.getByText('#1042')).toBeInTheDocument();
    expect(screen.getAllByText('2026-11-07 09:12:44').length).toBe(2);
    expect(screen.getByText(/cannot be changed or deleted/i)).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 1 })).not.toBeInTheDocument();
  });

  it('applies operator, record id and date filters (trimmed, digits only) from page 0', async () => {
    const user = userEvent.setup();
    render();
    await screen.findByText('@hilwa');
    await user.type(screen.getByLabelText('Operator'), '  hilwa ');
    await user.type(screen.getByLabelText('Record ID'), '10a4-2');
    expect(screen.getByLabelText('Record ID')).toHaveValue('1042');
    await user.type(screen.getByLabelText('From'), '2026-11-01');
    await user.type(screen.getByLabelText('To'), '2026-11-07');
    expect(auditApi.getPiiAudit).toHaveBeenCalledTimes(1); // nothing is sent until Apply
    await user.click(screen.getByRole('button', { name: 'Apply' }));
    await waitFor(() => expect(auditApi.getPiiAudit).toHaveBeenLastCalledWith({
      ...BASE, operator: 'hilwa', recordId: '1042', from: '2026-11-01', to: '2026-11-07',
    }));
  });

  it('an inverted date range is flagged and cannot be applied', async () => {
    const user = userEvent.setup();
    render();
    await screen.findByText('@hilwa');
    await user.type(screen.getByLabelText('From'), '2026-11-07');
    await user.type(screen.getByLabelText('To'), '2026-11-01');
    expect(screen.getByText('End date must be on or after the start date.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Apply' })).toBeDisabled();
  });

  it('paging keeps the filters; applying new filters returns to page 0; Reset clears everything', async () => {
    auditApi.getPiiAudit.mockResolvedValue(pageOf([row()], { totalPages: 3, totalItems: 45 }));
    const user = userEvent.setup();
    render();
    await screen.findByText('@hilwa');
    await user.type(screen.getByLabelText('Operator'), 'hilwa');
    await user.click(screen.getByRole('button', { name: 'Apply' }));
    await user.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(auditApi.getPiiAudit).toHaveBeenLastCalledWith({ ...BASE, page: 1, operator: 'hilwa' }));
    await user.type(screen.getByLabelText('Record ID'), '5');
    await user.click(screen.getByRole('button', { name: 'Apply' }));
    await waitFor(() => expect(auditApi.getPiiAudit).toHaveBeenLastCalledWith({ ...BASE, page: 0, operator: 'hilwa', recordId: '5' }));
    await user.click(screen.getByRole('button', { name: 'Reset' }));
    await waitFor(() => expect(auditApi.getPiiAudit).toHaveBeenLastCalledWith(BASE));
    expect(screen.getByLabelText('Operator')).toHaveValue('');
  });

  it('shows an empty state', async () => {
    auditApi.getPiiAudit.mockResolvedValue(pageOf([]));
    render();
    expect(await screen.findByText('No PII access has been recorded yet')).toBeInTheDocument();
  });

  it('is read-only and renders ledger text as plain text', async () => {
    auditApi.getPiiAudit.mockResolvedValue(pageOf([row({ justification: '<img src=x onerror="window.__auditPwned=1">' })]));
    const { container } = render();
    await screen.findByText('<img src=x onerror="window.__auditPwned=1">');
    expect(container.querySelector('img[src="x"]')).toBeNull();
    expect(window.__auditPwned).toBeUndefined();
    for (const name of [/delete/i, /edit/i, /remove/i]) {
      expect(screen.queryByRole('button', { name })).toBeNull();
    }
  });

  it('a load failure is shown in place of the table with a Retry that reloads', async () => {
    const user = userEvent.setup();
    auditApi.getPiiAudit.mockImplementation(async () => {
      throw { response: { status: 403, data: { message: 'You do not have permission to perform this action' } } };
    });
    render();
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent(/the pii audit log could not be loaded/i);
    expect(alert).toHaveTextContent('You do not have permission to perform this action');
    expect(screen.queryByText(/no pii access has been recorded/i)).not.toBeInTheDocument();

    auditApi.getPiiAudit.mockReset().mockResolvedValue(pageOf([row()]));
    await user.click(screen.getByRole('button', { name: 'Retry' }));
    expect(await screen.findByText('@hilwa')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('a failed refresh keeps the last records on screen', async () => {
    const user = userEvent.setup();
    render();
    await screen.findByText('@hilwa');
    auditApi.getPiiAudit.mockRejectedValue({ response: { status: 500, data: { message: 'Database busy' } } });
    await user.click(screen.getByRole('button', { name: /reset/i }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/showing the last loaded data\. database busy/i);
    expect(screen.getByText('@hilwa')).toBeInTheDocument();
  });

  it('toAuditParams never sends blank filters', () => {
    expect(toAuditParams({ operator: ' ', recordId: '', from: '', to: '' }, 2)).toEqual({ page: 2, size: 20 });
  });
});
