import React, { useEffect, useState } from 'react';
import { AlertOctagon, ArrowRight, CheckCircle2, ScrollText } from 'lucide-react';
import { transactionsApi, getErrorMessage } from '../api/client';
import Modal from './Modal';
import { Badge, Button, ErrorState, LevelBadge, Skeleton, StatusBadge, cx } from './ui';
import { formatAmount, formatDateTime, formatLatency } from './TransactionLedger';

function Fact({ label, children, mono = false }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs font-medium text-muted">{label}</dt>
      <dd className={cx('mt-0.5 text-sm text-fg break-words', mono && 'font-mono')}>{children}</dd>
    </div>
  );
}

const dash = (v) => (v === null || v === undefined || v === '' ? '—' : v);

/**
 * Transaction drill-down (FR-2.3) as a right-side sheet: summary, vertical hop timeline
 * and the correlated log entries. All customer fields arrive masked from the API.
 */
export default function TransactionModal({ trace, onClose, onViewCorrelatedLogs }) {
  // Hooks run unconditionally (rules of hooks); the null-trace guard comes after them
  const [correlatedLogs, setCorrelatedLogs] = useState([]);
  const [loadingLogs, setLoadingLogs] = useState(false);
  const [logsError, setLogsError] = useState(null);
  const [logsAttempt, setLogsAttempt] = useState(0);

  useEffect(() => {
    if (!trace?.transactionId) return undefined;
    let cancelled = false;
    setLoadingLogs(true);
    setLogsError(null);
    transactionsApi
      .getCorrelatedLogs(trace.transactionId)
      .then((res) => {
        if (!cancelled) setCorrelatedLogs(Array.isArray(res?.data) ? res.data : []);
      })
      .catch((err) => {
        // an error is not "no correlated entries"
        if (!cancelled) setLogsError(getErrorMessage(err, 'The correlated log entries could not be loaded.'));
      })
      .finally(() => {
        if (!cancelled) setLoadingLogs(false);
      });
    return () => {
      cancelled = true;
    };
  }, [trace, logsAttempt]);

  if (!trace) return null;

  const hops = [...(Array.isArray(trace.hops) ? trace.hops : [])].sort(
    (a, b) => (a.hopOrder ?? 0) - (b.hopOrder ?? 0)
  );
  const failed = trace.status === 'FAILED';
  const StatusIcon = failed ? AlertOctagon : CheckCircle2;

  return (
    <Modal
      variant="sheet"
      maxWidth="max-w-xl"
      title={trace.transactionId}
      description="Multi-hop transaction trace"
      onClose={onClose}
      icon={
        <span
          className={cx(
            'inline-flex h-8 w-8 items-center justify-center rounded-lg',
            failed ? 'bg-danger-soft text-danger' : 'bg-success-soft text-success'
          )}
        >
          <StatusIcon className="w-4 h-4" aria-hidden="true" />
        </span>
      }
      footer={
        <>
          <Button variant="secondary" onClick={onClose}>Close</Button>
          {onViewCorrelatedLogs && (
            <Button icon={ScrollText} onClick={() => onViewCorrelatedLogs(trace.transactionId)}>
              View correlated logs
            </Button>
          )}
        </>
      }
    >
      {/* Summary */}
      <section aria-label="Summary" className="rounded-2xl border border-line bg-surface-2 p-4">
        <div className="flex flex-wrap items-center gap-2 mb-4">
          <StatusBadge status={trace.status} />
          {trace.executionStatus && <Badge tone="neutral" className="font-mono" title="ISO 20022 transaction status">{trace.executionStatus}</Badge>}
          {trace.responseCode && trace.responseCode !== trace.executionStatus && (
            <Badge tone="neutral" className="font-mono" title="Response code">{trace.responseCode}</Badge>
          )}
          <span className="text-sm text-muted">{hops.length} hops</span>
        </div>
        <dl className="grid grid-cols-2 gap-x-6 gap-y-3">
          <Fact label="Amount">{formatAmount(trace.amount, trace.currency)}</Fact>
          <Fact label="Total latency">{formatLatency(trace.totalLatencyMs)}</Fact>
          <Fact label="Started" mono>{formatDateTime(trace.startTime)}</Fact>
          <Fact label="Ended" mono>{formatDateTime(trace.endTime)}</Fact>
          <Fact label="Channel">{dash(trace.channel)}</Fact>
          <Fact label="Route" mono>
            <span className="inline-flex items-center gap-1">
              {dash(trace.senderBank)}
              <ArrowRight className="w-3 h-3 text-subtle" aria-hidden="true" />
              {dash(trace.receiverBank)}
            </span>
          </Fact>
          <Fact label="Debtor (masked)">
            {dash(trace.debtorName)}
            {trace.sourceAccount && <span className="block font-mono text-xs text-muted">{trace.sourceAccount}</span>}
          </Fact>
          <Fact label="Creditor (masked)">
            {dash(trace.creditorName)}
            {trace.destinationAccount && <span className="block font-mono text-xs text-muted">{trace.destinationAccount}</span>}
          </Fact>
          {trace.ipsMessageId && <Fact label="IPS message ID" mono>{trace.ipsMessageId}</Fact>}
          {trace.remarks && <Fact label="Remarks">{trace.remarks}</Fact>}
        </dl>
        {failed && trace.failureReason && (
          <p role="note" className="mt-4 rounded-xl border border-danger/25 bg-danger-soft p-3 text-sm text-danger">
            <span className="font-semibold">Failure: </span>
            {trace.failureReason}
          </p>
        )}
        {trace.rejectReason && trace.rejectReason !== trace.failureReason && (
          <p role="note" className="mt-3 rounded-xl border border-line bg-surface p-3 text-sm text-fg">
            <span className="font-semibold">Reject reason: </span>
            {trace.rejectReason}
          </p>
        )}
        {trace.status === 'TIMED_OUT' && (
          <p role="note" className="mt-4 rounded-xl border border-warning/25 bg-warning-soft p-3 text-sm text-warning">
            <span className="font-semibold">Timed out: </span>
            {trace.failureReason || 'No final status arrived in time.'} It returns to “in progress” if more hops arrive.
          </p>
        )}
      </section>

      {/* Hop timeline */}
      <section aria-labelledby="hop-timeline-title" className="mt-6">
        <h3 id="hop-timeline-title" className="text-sm font-semibold text-fg mb-3">Hop timeline</h3>
        {hops.length === 0 ? (
          <p className="text-sm text-muted">No hops were correlated for this transaction.</p>
        ) : (
          <ol className="relative">
            {hops.map((hop, index) => {
              const ok = hop.status !== 'FAILED';
              const last = index === hops.length - 1;
              return (
                <li key={hop.id ?? `${hop.hopOrder}-${hop.serverName}`} className="relative flex gap-3 pb-5 last:pb-0">
                  {!last && <span className="absolute left-[13px] top-7 bottom-0 w-px bg-line-strong" aria-hidden="true" />}
                  <span
                    className={cx(
                      'relative z-10 inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-xs font-semibold',
                      ok ? 'bg-success-soft text-success ring-1 ring-success/30' : 'bg-danger-soft text-danger ring-1 ring-danger/30'
                    )}
                    aria-label={`Hop ${index + 1}`}
                  >
                    {index + 1}
                  </span>
                  <div className="min-w-0 flex-1 rounded-xl border border-line bg-surface p-3">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="font-mono text-sm font-medium text-fg">{hop.serverName}</span>
                      <StatusBadge status={hop.status} />
                      {hop.responseCode && <Badge tone="neutral" className="font-mono" title="Response code">{hop.responseCode}</Badge>}
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-muted">
                      <span>{dash(hop.serviceName)}</span>
                      <span>
                        Latency: <span className="font-semibold text-fg tabular">{formatLatency(hop.latencyMs)}</span>
                      </span>
                      {hop.requestTimestamp && <span className="font-mono">{formatDateTime(hop.requestTimestamp)}</span>}
                    </div>
                    {hop.errorMessage && (
                      <p className="mt-2 rounded-lg bg-danger-soft px-2.5 py-1.5 text-xs text-danger break-words">{hop.errorMessage}</p>
                    )}
                  </div>
                </li>
              );
            })}
          </ol>
        )}
      </section>

      {/* Correlated logs */}
      <section aria-labelledby="correlated-logs-title" className="mt-6">
        <h3 id="correlated-logs-title" className="text-sm font-semibold text-fg mb-3">
          Correlated logs <span className="text-muted font-normal">({correlatedLogs.length})</span>
        </h3>
        {loadingLogs ? (
          <div className="space-y-2" aria-hidden="true">
            <Skeleton className="h-10 w-full" />
            <Skeleton className="h-10 w-full" />
          </div>
        ) : logsError ? (
          <ErrorState title="Correlated logs could not be loaded" message={logsError} onRetry={() => setLogsAttempt((n) => n + 1)} />
        ) : correlatedLogs.length === 0 ? (
          <p className="text-sm text-muted">No correlated log entries.</p>
        ) : (
          <ul className="divide-y divide-line rounded-xl border border-line">
            {correlatedLogs.map((entry) => (
              <li key={entry.id} className="px-3 py-2.5">
                <div className="flex flex-wrap items-center gap-2 text-xs text-muted">
                  <LevelBadge level={entry.logLevel} />
                  <span className="font-mono">{formatDateTime(entry.timestamp)}</span>
                  <span className="font-mono">{entry.serverName}</span>
                  <span>{entry.serviceName}</span>
                </div>
                <p className="mt-1 text-sm text-fg break-words">{entry.message}</p>
              </li>
            ))}
          </ul>
        )}
      </section>
    </Modal>
  );
}
