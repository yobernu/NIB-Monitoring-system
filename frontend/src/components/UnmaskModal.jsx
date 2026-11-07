import React, { useId, useState } from 'react';
import { KeyRound, ShieldAlert, ShieldCheck } from 'lucide-react';
import Modal from './Modal';
import { Button, Textarea, cx } from './ui';
import { logsApi, getErrorMessage } from '../api/client';

export const JUSTIFICATION_MIN = 10;
export const JUSTIFICATION_MAX = 500;

/**
 * Audited PII unmasking (FR-4.3 / FR-4.4).
 * The justification is mandatory (10–500 chars after trimming). Unmasked values live only in
 * this component's state, are never persisted, and are wiped when the dialog closes.
 */
export default function UnmaskModal({ logEntry, onClose }) {
  const [justification, setJustification] = useState('');
  const [unmasked, setUnmasked] = useState(null);
  const [error, setError] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const fieldId = useId();
  const counterId = useId();

  const trimmed = justification.trim();
  const valid = trimmed.length >= JUSTIFICATION_MIN && trimmed.length <= JUSTIFICATION_MAX;

  const close = () => {
    setUnmasked(null);
    setJustification('');
    onClose?.();
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!valid || submitting) return;
    setError(null);
    setSubmitting(true);
    try {
      const res = await logsApi.unmask(logEntry.id, trimmed);
      setUnmasked(res.data || {});
    } catch (err) {
      setError(getErrorMessage(err, 'Customer data could not be unmasked.'));
    } finally {
      setSubmitting(false);
    }
  };

  const row = (label, value) =>
    value ? (
      <div className="flex items-baseline justify-between gap-4 py-2 border-b border-line last:border-b-0">
        <dt className="text-sm text-muted">{label}</dt>
        <dd className="font-mono text-sm font-semibold text-fg break-all text-right">{value}</dd>
      </div>
    ) : null;

  return (
    <Modal
      title="Authorized Customer PII Inspection"
      onClose={close}
      maxWidth="max-w-lg"
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary">
          <ShieldCheck className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <div className="mb-4 flex gap-2.5 rounded-xl border border-accent/30 bg-accent-soft p-3 text-sm text-fg" data-testid="audit-notice">
        <ShieldAlert className="w-4 h-4 mt-0.5 shrink-0 text-accent-fg dark:text-accent" aria-hidden="true" />
        <p className="leading-relaxed">
          This action is audited. Unmasking customer data creates an immutable compliance record with your staff ID,
          client IP, timestamp and the justification you provide. Do not copy or store the revealed values.
        </p>
      </div>

      {unmasked ? (
        <div data-testid="unmasked-data">
          <p className="text-sm font-semibold text-success mb-2">Revealed customer data</p>
          <dl className="rounded-xl border border-line bg-surface-2 px-4 py-1">
            {row('Phone number', unmasked.phoneNumber)}
            {row('Account number', unmasked.accountNumber)}
            {row('Creditor account', unmasked.creditorAccount)}
            {row('Debtor name', unmasked.debtorName)}
            {row('Creditor name', unmasked.creditorName)}
          </dl>
          {unmasked.auditId && (
            <p className="mt-3 text-xs text-muted">
              Audit record: <span className="font-mono font-semibold text-fg">{unmasked.auditId}</span>
            </p>
          )}
          <div className="flex justify-end pt-4">
            <Button variant="secondary" onClick={close}>Close</Button>
          </div>
        </div>
      ) : (
        <form onSubmit={handleSubmit} noValidate className="space-y-4">
          {error && (
            <div role="alert" className="rounded-xl border border-danger/25 bg-danger-soft p-3 text-sm font-medium text-danger">
              {error}
            </div>
          )}
          <div className="flex flex-col gap-1.5">
            <label htmlFor={fieldId} className="text-sm font-medium text-fg">
              Business justification (required)
            </label>
            <Textarea
              id={fieldId}
              rows={3}
              maxLength={JUSTIFICATION_MAX}
              placeholder="e.g. Dispute investigation ticket #CR-88219"
              value={justification}
              onChange={(e) => setJustification(e.target.value)}
              aria-describedby={counterId}
              aria-invalid={justification.length > 0 && !valid}
              className="resize-none"
            />
            <p
              id={counterId}
              className={cx('text-xs', valid || trimmed.length === 0 ? 'text-muted' : 'text-danger')}
            >
              {trimmed.length}/{JUSTIFICATION_MAX} characters (minimum {JUSTIFICATION_MIN})
            </p>
          </div>
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={close}>Cancel</Button>
            <Button type="submit" icon={KeyRound} disabled={!valid} loading={submitting}>
              {submitting ? 'Authorizing...' : 'Authorize & Unmask'}
            </Button>
          </div>
        </form>
      )}
    </Modal>
  );
}
