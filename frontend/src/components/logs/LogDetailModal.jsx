import React, { useEffect, useRef, useState } from 'react';
import { Check, Copy, KeyRound } from 'lucide-react';
import Modal from '../Modal';
import { Button, LevelBadge } from '../ui';
import { AccountVerificationBadge, ModeBadge, MaskedAccount, MaskedPhone } from './LogBadges';
import { formatLogTime, hasMaskedPii } from './logFormat';

function CopyButton({ text, label }) {
  const [copied, setCopied] = useState(false);
  const timer = useRef(null);
  useEffect(() => () => clearTimeout(timer.current), []);

  const copy = async () => {
    if (!text) return;
    try {
      await navigator.clipboard?.writeText(text);
      setCopied(true);
      clearTimeout(timer.current);
      timer.current = setTimeout(() => setCopied(false), 2000);
    } catch {
      // clipboard unavailable (insecure context / permissions) — nothing to do
    }
  };
  return (
    <Button size="xs" variant="ghost" icon={copied ? Check : Copy} onClick={copy} aria-label={label}>
      {copied ? 'Copied' : 'Copy'}
    </Button>
  );
}

function DetailRow({ label, children }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs font-medium text-muted">{label}</dt>
      <dd className="mt-1 text-sm text-fg break-words">{children}</dd>
    </div>
  );
}

/** Full detail of one (masked) log entry with copy helpers and the audited unmask entry point. */
export default function LogDetailModal({ log, onClose, onSelectTx, canUnmask, onUnmask }) {
  return (
    <Modal
      title={`Log entry #${log.id}`}
      onClose={onClose}
      maxWidth="max-w-2xl"
      footer={<Button variant="secondary" onClick={onClose}>Close</Button>}
    >
      <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-4">
        <DetailRow label="Timestamp">
          <span className="font-mono tabular">{formatLogTime(log.timestamp)}</span>
        </DetailRow>
        <DetailRow label="Level">
          <LevelBadge level={log.logLevel} />
        </DetailRow>
        <DetailRow label="Server">
          <span className="font-mono">{log.serverName || '—'}</span>
          {log.serverIp && <span className="ml-2 text-xs text-muted font-mono">{log.serverIp}</span>}
        </DetailRow>
        <DetailRow label="Service">{log.serviceName || '—'}</DetailRow>
        <DetailRow label="Channel">{log.channel ? log.channel.replace(/_/g, ' ') : '—'}</DetailRow>
        <DetailRow label="Transaction">
          {log.transactionId ? (
            <button
              type="button"
              onClick={() => {
                onClose();
                onSelectTx(log.transactionId);
              }}
              className="font-mono text-primary hover:underline underline-offset-2 cursor-pointer"
            >
              {log.transactionId}
            </button>
          ) : (
            <span className="text-subtle">—</span>
          )}
        </DetailRow>
        <DetailRow label="Mode">
          <ModeBadge online={log.isOnline} />
        </DetailRow>
        <DetailRow label="Account (masked)">
          <div className="flex flex-wrap items-center gap-2">
            <MaskedAccount log={log} />
            <AccountVerificationBadge log={log} />
            {canUnmask && hasMaskedPii(log) && (
              <Button size="xs" variant="soft" icon={KeyRound} onClick={() => onUnmask(log)}>
                Unmask
              </Button>
            )}
          </div>
        </DetailRow>
        <DetailRow label="Phone (masked)">
          <MaskedPhone log={log} />
        </DetailRow>
      </dl>

      <div className="mt-6 space-y-4">
        <section>
          <div className="flex items-center justify-between mb-1.5">
            <h3 className="text-xs font-medium text-muted">Message</h3>
            <CopyButton text={log.message} label="Copy message" />
          </div>
          <p className="rounded-xl bg-surface-2 border border-line p-3 text-sm text-fg break-words">{log.message || '—'}</p>
        </section>
        {log.exceptionDetails && (
          <section>
            <div className="flex items-center justify-between mb-1.5">
              <h3 className="text-xs font-medium text-muted">Exception</h3>
              <CopyButton text={log.exceptionDetails} label="Copy exception" />
            </div>
            <pre className="rounded-xl bg-danger-soft border border-danger/20 p-3 text-xs text-danger font-mono whitespace-pre-wrap break-words">
              {log.exceptionDetails}
            </pre>
          </section>
        )}
        {log.rawLog && log.rawLog !== log.message && (
          <section>
            <div className="flex items-center justify-between mb-1.5">
              <h3 className="text-xs font-medium text-muted">Raw log line (masked)</h3>
              <CopyButton text={log.rawLog} label="Copy raw log" />
            </div>
            <pre className="rounded-xl bg-surface-2 border border-line p-3 text-xs text-fg font-mono whitespace-pre-wrap break-all max-h-60 overflow-y-auto scroll-thin">
              {log.rawLog}
            </pre>
          </section>
        )}
      </div>
    </Modal>
  );
}
