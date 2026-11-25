import React, { useEffect, useState } from 'react';
import { ArrowLeftRight, ArrowRight, CheckCircle2, Clock, Inbox, RefreshCw, XCircle } from 'lucide-react';
import { transactionsApi, getErrorMessage } from '../api/client';
import { useTelemetry } from '../state/TelemetryProvider';
import {
  Button,
  Card,
  CardHeader,
  EmptyState,
  ErrorState,
  IconButton,
  Pagination,
  SearchInput,
  Select,
  Skeleton,
  StaleDataNotice,
  StatCard,
  StatusBadge,
  Table,
  TBody,
  TD,
  TH,
  THead,
  TR,
  cx,
} from './ui';

export const TX_PAGE_SIZE = 15;

const STATUS_OPTIONS = [
  { value: 'ALL', label: 'All statuses' },
  { value: 'SUCCESS', label: 'Successful' },
  { value: 'FAILED', label: 'Failed' },
  { value: 'IN_PROGRESS', label: 'In progress' },
  { value: 'TIMED_OUT', label: 'Timed out' },
];

export function formatAmount(amount, currency) {
  if (amount === null || amount === undefined || amount === '') return '—';
  const n = Number(amount);
  if (Number.isNaN(n)) return '—';
  return `${n.toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })} ${currency || ''}`.trim();
}

export function formatDateTime(value) {
  return value ? String(value).replace('T', ' ').substring(0, 19) : '—';
}

function Route({ tx }) {
  if (tx.senderBank || tx.receiverBank) {
    return (
      <span className="inline-flex items-center gap-1 font-mono text-xs">
        {tx.senderBank || '—'}
        <ArrowRight className="w-3 h-3 text-subtle" aria-hidden="true" />
        {tx.receiverBank || '—'}
      </span>
    );
  }
  return <span className="text-sm text-muted">{tx.channel || '—'}</span>;
}

/**
 * /transactions ledger (FR-2.3): KPI strip, search + status filters, server-side paged table.
 * "Trace" opens the hop timeline; "Logs" jumps to the correlated log entries.
 */
export default function TransactionLedger({ onSelectTx, onViewLogs }) {
  const { version } = useTelemetry();
  const [transactions, setTransactions] = useState([]);
  const [loading, setLoading] = useState(false);
  const [stats, setStats] = useState(null);
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState('ALL');
  const [currentPage, setCurrentPage] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [totalItems, setTotalItems] = useState(0);
  const [error, setError] = useState(null);

  const fetchTransactions = async (page = 0, currentSearch = search, currentStatus = status) => {
    setLoading(true);
    try {
      const params = { page, size: TX_PAGE_SIZE };
      if (currentSearch && currentSearch.trim()) params.search = currentSearch.trim();
      if (currentStatus && currentStatus !== 'ALL') params.status = currentStatus;

      const [txRes, statsRes] = await Promise.all([
        transactionsApi.getTransactions(params),
        transactionsApi.getStats().catch(() => ({ data: null })),
      ]);

      setTransactions(txRes.data.transactions || []);
      setCurrentPage(txRes.data.currentPage || 0);
      setTotalPages(txRes.data.totalPages || 1);
      setTotalItems(txRes.data.totalItems || 0);
      if (statsRes?.data) setStats(statsRes.data);
      setError(null);
    } catch (err) {
      // keep the last good page on screen and say why the refresh failed
      setError(getErrorMessage(err, 'The transaction ledger could not be loaded.'));
      console.error('Failed to load transaction ledger', err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchTransactions(0, search, status);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status]);

  // Top-bar "Refresh" reloads the current page
  useEffect(() => {
    if (version > 0) fetchTransactions(currentPage, search, status);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [version]);

  const handleSearchSubmit = (e) => {
    e.preventDefault();
    setCurrentPage(0);
    fetchTransactions(0, search, status);
  };

  const total = stats ? Number(stats.totalTransactions) || 0 : Number(totalItems) || 0;
  const successCount = stats ? Number(stats.successCount) || 0 : 0;
  const failedCount = stats ? Number(stats.failedCount) || 0 : 0;
  const successRate = total > 0 ? Math.round((successCount / total) * 100) : null;
  const showSkeleton = loading && transactions.length === 0;

  return (
    <div className="space-y-6">
      {/* KPI strip */}
      <div className="grid grid-cols-2 xl:grid-cols-4 gap-4">
        <StatCard label="Total transactions" value={total.toLocaleString()} icon={ArrowLeftRight} tone="primary" footnote="Correlated across all channels" />
        <StatCard
          label="Successful"
          value={successCount.toLocaleString()}
          icon={CheckCircle2}
          tone="success"
          footnote={successRate === null ? 'No transactions yet' : `${successRate}% settlement rate`}
        />
        <StatCard label="Failed" value={failedCount.toLocaleString()} icon={XCircle} tone="danger" footnote="Rejected or timed out" />
        <StatCard
          label="Avg latency"
          value={`${stats?.averageLatencyMs ?? 0} ms`}
          icon={Clock}
          tone="accent"
          footnote={`${(Number(stats?.activeHops) || 0).toLocaleString()} hops correlated (24 h)`}
        />
      </div>

      <Card padded={false} className="overflow-hidden">
        <div className="px-5 pt-5">
          <CardHeader
            title="Transaction ledger"
            description={`${(Number(totalItems) || 0).toLocaleString()} transactions · customer data masked`}
            actions={
              <IconButton
                icon={RefreshCw}
                label="Refresh ledger"
                variant="secondary"
                size="sm"
                disabled={loading}
                onClick={() => fetchTransactions(currentPage, search, status)}
                className={cx(loading && '[&_svg]:animate-spin')}
              />
            }
          />
          <div className="flex flex-col sm:flex-row sm:items-center gap-3 pb-4">
            <form role="search" onSubmit={handleSearchSubmit} className="flex flex-1 items-center gap-2 min-w-0">
              <SearchInput
                aria-label="Search transactions"
                size="sm"
                className="flex-1 min-w-0"
                placeholder="Search by Transaction ID, Account, Debtor, Bank, or Remarks..."
                value={search}
                maxLength={200}
                onChange={(e) => setSearch(e.target.value)}
              />
              <Button type="submit" size="sm">Search</Button>
            </form>
            <Select
              aria-label="Status"
              size="sm"
              className="w-full sm:w-44"
              value={status}
              onChange={(e) => setStatus(e.target.value)}
            >
              {STATUS_OPTIONS.map((o) => (
                <option key={o.value} value={o.value}>{o.label}</option>
              ))}
            </Select>
          </div>
        </div>

        {error && transactions.length > 0 && (
          <StaleDataNotice className="mx-5 mb-4" message={error} onRetry={() => fetchTransactions(currentPage, search, status)} retrying={loading} />
        )}

        <Table caption="Transaction ledger" className={cx(loading && transactions.length > 0 && 'opacity-70 transition-opacity')}>
          <THead>
            <tr>
              <TH>Transaction</TH>
              <TH>Status</TH>
              <TH align="right">Amount</TH>
              <TH>Route</TH>
              <TH align="right">Hops</TH>
              <TH align="right">Latency</TH>
              <TH>Started</TH>
              <TH align="right">Actions</TH>
            </tr>
          </THead>
          <TBody>
            {showSkeleton &&
              Array.from({ length: 5 }).map((_, i) => (
                <tr key={`sk-${i}`} aria-hidden="true">
                  {Array.from({ length: 8 }).map((__, j) => (
                    <TD key={j}><Skeleton className="h-4 w-full max-w-[120px]" /></TD>
                  ))}
                </tr>
              ))}

            {!showSkeleton && transactions.length === 0 && (
              <tr>
                <td colSpan={8}>
                  {error ? (
                    <ErrorState
                      title="Transactions could not be loaded"
                      message={error}
                      retrying={loading}
                      onRetry={() => fetchTransactions(currentPage, search, status)}
                    />
                  ) : (
                    <EmptyState icon={Inbox} title="No transactions found" description="Try a different search term or status filter." />
                  )}
                </td>
              </tr>
            )}

            {!showSkeleton &&
              transactions.map((tx) => (
                <TR key={tx.id || tx.transactionId}>
                  <TD className="whitespace-nowrap">
                    <div className="font-mono text-sm font-medium text-fg">{tx.transactionId}</div>
                    {tx.ipsMessageId && (
                      <div className="text-xs text-muted font-mono truncate max-w-[180px]" title={tx.ipsMessageId}>
                        {tx.ipsMessageId}
                      </div>
                    )}
                  </TD>
                  <TD className="whitespace-nowrap">
                    <StatusBadge status={tx.status} />
                    {(tx.responseCode || tx.executionStatus) && (tx.responseCode || tx.executionStatus) !== tx.status && (
                      <span className="ml-1.5 text-xs font-mono text-muted" title="Response / status code">{tx.responseCode || tx.executionStatus}</span>
                    )}
                  </TD>
                  <TD align="right" className="whitespace-nowrap tabular font-medium">{formatAmount(tx.amount, tx.currency)}</TD>
                  <TD className="whitespace-nowrap"><Route tx={tx} /></TD>
                  <TD align="right" className="tabular">{tx.hops?.length || tx.hopCount || 0}</TD>
                  <TD align="right" className="whitespace-nowrap tabular">{tx.totalLatencyMs ?? 0} ms</TD>
                  <TD className="whitespace-nowrap font-mono text-xs text-muted tabular">{formatDateTime(tx.startTime)}</TD>
                  <TD align="right" className="whitespace-nowrap">
                    <div className="inline-flex items-center gap-1.5">
                      <Button size="xs" variant="soft" title="Inspect end-to-end hop flow" onClick={() => onSelectTx?.(tx.transactionId)}>
                        Trace
                      </Button>
                      <Button size="xs" variant="secondary" title="View correlated system logs" onClick={() => onViewLogs?.(tx.transactionId)}>
                        Logs
                      </Button>
                    </div>
                  </TD>
                </TR>
              ))}
          </TBody>
        </Table>

        <Pagination
          page={currentPage}
          totalPages={totalPages}
          totalItems={totalItems}
          pageSize={TX_PAGE_SIZE}
          onPageChange={(p) => fetchTransactions(p, search, status)}
          itemLabel="transactions"
          disabled={loading}
        />
      </Card>
    </div>
  );
}
