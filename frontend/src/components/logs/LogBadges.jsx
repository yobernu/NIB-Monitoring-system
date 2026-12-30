import React from 'react';
import { History, Radio, ShieldAlert, ShieldCheck } from 'lucide-react';
import { Badge } from '../ui';
import { hasMaskedPii } from './logFormat';

export function ModeBadge({ online }) {
  return online ? (
    <Badge tone="success">
      <Radio className="w-3 h-3" aria-hidden="true" />
      Online
    </Badge>
  ) : (
    <Badge tone="neutral">
      <History className="w-3 h-3" aria-hidden="true" />
      History
    </Badge>
  );
}

/** Masked account numbers (debtor and optional creditor) as delivered by the API. */
export function MaskedAccount({ log }) {
  if (!log?.accountNumber && !log?.creditorAccount) return <span className="text-subtle">—</span>;
  return (
    <div className="font-mono text-xs leading-5 tabular whitespace-nowrap">
      {log.accountNumber && <div>{log.accountNumber}</div>}
      {log.creditorAccount && <div className="text-muted">To: {log.creditorAccount}</div>}
    </div>
  );
}

/** Masked customer phone number as delivered by the API. */
export function MaskedPhone({ log }) {
  if (!log?.phoneNumber) return <span className="text-subtle">—</span>;
  return <span className="font-mono text-xs leading-5 tabular whitespace-nowrap">{log.phoneNumber}</span>;
}

/** Masked customer identifiers as delivered by the API (never unmasked here). */
export function MaskedCustomer({ log }) {
  if (!hasMaskedPii(log)) return <span className="text-subtle">—</span>;
  return (
    <div className="font-mono text-xs leading-5 tabular whitespace-nowrap">
      {log.accountNumber && <div>Acc: {log.accountNumber}</div>}
      {log.creditorAccount && <div className="text-muted">To: {log.creditorAccount}</div>}
      {log.phoneNumber && <div className="text-muted">Ph: {log.phoneNumber}</div>}
    </div>
  );
}

/**
 * FR-3.2: whether the (masked) customer account is a Nib 7000-series account, as verified by the backend
 * before masking (`customerAccountVerified`). Nothing is shown when the log has no account or the server
 * did not report the check.
 */
export function AccountVerificationBadge({ log }) {
  if (!log?.accountNumber) return null;
  if (log.customerAccountVerified === true) {
    return (
      <Badge tone="success" title="The account is a 12-digit Nib 7000-series customer account (checked before masking)">
        <ShieldCheck className="w-3 h-3" aria-hidden="true" />
        Verified 7000-series
      </Badge>
    );
  }
  if (log.customerAccountVerified === false) {
    return (
      <Badge tone="warning" title="The account is not a 12-digit Nib 7000-series customer account">
        <ShieldAlert className="w-3 h-3" aria-hidden="true" />
        Unverified account
      </Badge>
    );
  }
  return null;
}
