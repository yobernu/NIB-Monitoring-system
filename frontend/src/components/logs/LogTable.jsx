import React, { memo } from 'react';
import { FileSearch, KeyRound } from 'lucide-react';
import { EmptyState, IconButton, LevelBadge, Skeleton, Table, TBody, TD, TH, THead, TR, cx } from '../ui';
import { ModeBadge, MaskedAccount, MaskedPhone } from './LogBadges';
import { formatLogTime, hasMaskedPii } from './logFormat';

const COLUMN_COUNT = 9;

/**
 * One log row. Memoised: polling replaces the page data every few seconds, and rows whose log object and
 * callbacks are unchanged are not re-rendered.
 */
const LogRow = memo(function LogRow({ log, canUnmask, onOpen, onUnmask, onSelectTx }) {
  const hasAccount = Boolean(log?.accountNumber || log?.creditorAccount);
  const unmaskButton = canUnmask && hasMaskedPii(log) && (
    <IconButton
      icon={KeyRound}
      size="sm"
      variant="soft"
      label="Unmask customer PII"
      onClick={(e) => {
        e.stopPropagation();
        onUnmask(log);
      }}
    />
  );

  return (
    <TR
      onClick={() => onOpen(log)}
      label={`Open log entry: ${formatLogTime(log.timestamp)} ${log.logLevel || ''} ${log.serviceName || ''}`.trim()}
    >
      <TD className="font-mono text-xs text-muted tabular whitespace-nowrap">{formatLogTime(log.timestamp)}</TD>
      <TD><LevelBadge level={log.logLevel} /></TD>
      <TD className="whitespace-nowrap">
        <span className="block max-w-[11rem] truncate" title={log.serviceName}>{log.serviceName || '—'}</span>
        <span className="block font-mono text-xs text-muted">{log.serverName || '—'}</span>
      </TD>
      <TD className="hidden xl:table-cell whitespace-nowrap">
        {log.channel
          ? <span className="text-xs text-muted" title={log.channel}>{log.channel.replace(/_/g, ' ')}</span>
          : <span className="text-muted">—</span>}
      </TD>
      <TD className="whitespace-nowrap">
        {log.transactionId ? (
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onSelectTx(log.transactionId);
            }}
            title="Trace this transaction across all hops"
            className="font-mono text-xs font-medium text-primary hover:underline underline-offset-2 cursor-pointer"
          >
            {log.transactionId}
          </button>
        ) : (
          <span className="text-subtle">—</span>
        )}
      </TD>
      <TD>
        <div className="flex items-center gap-1.5">
          <MaskedAccount log={log} />
          {hasAccount && unmaskButton}
        </div>
      </TD>
      <TD>
        <div className="flex items-center gap-1.5">
          <MaskedPhone log={log} />
          {!hasAccount && unmaskButton}
        </div>
      </TD>
      <TD>
        <button
          type="button"
          onClick={(e) => {
            e.stopPropagation();
            onOpen(log);
          }}
          title={log.message}
          className="block max-w-[15rem] xl:max-w-[18rem] 2xl:max-w-[26rem] truncate text-left text-fg hover:text-primary cursor-pointer"
        >
          {log.message || '—'}
        </button>
      </TD>
      <TD className="hidden 2xl:table-cell"><ModeBadge online={log.isOnline} /></TD>
    </TR>
  );
});

/** Log entries table with skeleton and empty states. Callbacks should be stable for row memoisation to pay off. */
export default function LogTable({ logs, loading, canUnmask, onOpen, onUnmask, onSelectTx }) {
  const showSkeleton = loading && logs.length === 0;
  return (
    <Table caption="Log entries" className={cx(loading && logs.length > 0 && 'opacity-70 transition-opacity')}>
      <THead>
        <tr>
          <TH>Time</TH>
          <TH>Level</TH>
          <TH>Service / server</TH>
          <TH className="hidden xl:table-cell">Channel</TH>
          <TH>Transaction</TH>
          <TH>Account</TH>
          <TH>Phone</TH>
          <TH>Message</TH>
          <TH className="hidden 2xl:table-cell">Mode</TH>
        </tr>
      </THead>
      <TBody>
        {showSkeleton &&
          Array.from({ length: 6 }).map((_, i) => (
            <tr key={`sk-${i}`} aria-hidden="true">
              {Array.from({ length: COLUMN_COUNT }).map((__, j) => (
                <TD key={j}><Skeleton className="h-4 w-full max-w-[140px]" /></TD>
              ))}
            </tr>
          ))}

        {!showSkeleton && logs.length === 0 && (
          <tr>
            <td colSpan={COLUMN_COUNT}>
              <EmptyState
                icon={FileSearch}
                title="No log entries match these filters"
                description="Try another mode, server, level or search term."
              />
            </td>
          </tr>
        )}

        {!showSkeleton &&
          logs.map((log) => (
            <LogRow
              key={log.id}
              log={log}
              canUnmask={canUnmask}
              onOpen={onOpen}
              onUnmask={onUnmask}
              onSelectTx={onSelectTx}
            />
          ))}
      </TBody>
    </Table>
  );
}
