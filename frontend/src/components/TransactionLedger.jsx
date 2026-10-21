import React, { useState, useEffect } from 'react';
import { transactionsApi } from '../api/client';
import { Search, Filter, RefreshCw, ArrowRight, CheckCircle2, AlertOctagon, Clock, Layers, Building, Eye, ListFilter } from 'lucide-react';

export default function TransactionLedger({ onSelectTx, onViewLogs }) {
  const [transactions, setTransactions] = useState([]);
  const [loading, setLoading] = useState(false);
  const [stats, setStats] = useState(null);
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState('ALL');
  const [currentPage, setCurrentPage] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [totalItems, setTotalItems] = useState(0);

  const fetchTransactions = async (page = 0, currentSearch = search, currentStatus = status) => {
    setLoading(true);
    try {
      const params = {
        page,
        size: 15,
      };
      if (currentSearch && currentSearch.trim()) {
        params.search = currentSearch.trim();
      }
      if (currentStatus && currentStatus !== 'ALL') {
        params.status = currentStatus;
      }

      const [txRes, statsRes] = await Promise.all([
        transactionsApi.getTransactions(params),
        transactionsApi.getStats().catch(() => ({ data: null }))
      ]);

      setTransactions(txRes.data.transactions || []);
      setCurrentPage(txRes.data.currentPage || 0);
      setTotalPages(txRes.data.totalPages || 1);
      setTotalItems(txRes.data.totalItems || 0);

      if (statsRes && statsRes.data) {
        setStats(statsRes.data);
      }
    } catch (err) {
      console.error('Failed to load transaction ledger', err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchTransactions(0, search, status);
  }, [status]);

  const handleSearchSubmit = (e) => {
    e.preventDefault();
    setCurrentPage(0);
    fetchTransactions(0, search, status);
  };

  const handleReset = () => {
    setSearch('');
    setStatus('ALL');
    setCurrentPage(0);
    fetchTransactions(0, '', 'ALL');
  };

  const successRate = stats && stats.totalTransactions > 0
    ? Math.round((stats.successCount / stats.totalTransactions) * 100)
    : 100;

  return (
    <div className="space-y-6 animate-fadeIn">
      {/* Header & Subtitle */}
      <div className="flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div>
          <h2 className="text-xl font-black text-white flex items-center space-x-2.5">
            <div className="p-1 rounded-lg bg-[#D4AF37]/15 border border-[#D4AF37]/30">
              <Building className="w-4 h-4 text-[#FDE047]" />
            </div>
            <span>Core Business Transactions Ledger</span>
          </h2>
          <p className="text-xs text-[#A89F9E] font-medium mt-0.5">
            Structured ISO 20022 Interbank Settlement, Routing Flows & Multi-Hop Audit Trail
          </p>
        </div>

        {/* Live Refresh Button */}
        <button
          onClick={() => fetchTransactions(currentPage, search, status)}
          disabled={loading}
          className="self-start md:self-auto px-4 py-2 rounded-full text-xs font-black btn-gold-gradient transition-all flex items-center space-x-2 shadow-md cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 text-[#0D0A09] ${loading ? 'animate-spin' : ''}`} />
          <span>Refresh Ledger</span>
        </button>
      </div>

      {/* KPI Overview Cards */}
      <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
        <div className="rounded-2xl luxury-glass p-4 honeycomb-card">
          <span className="text-[10px] uppercase font-bold text-[#A89F9E]">Total Transactions</span>
          <div className="text-2xl font-black bg-gradient-to-r from-[#FFF2A3] via-[#F59E0B] to-[#D4AF37] bg-clip-text text-transparent mt-1">
            {stats ? (Number(stats.totalTransactions) || 0).toLocaleString() : (Number(totalItems) || 0).toLocaleString()}
          </div>
          <span className="text-[10px] text-stone-400 font-medium">Recorded across all channels</span>
        </div>

        <div className="rounded-2xl luxury-glass p-4 honeycomb-card">
          <span className="text-[10px] uppercase font-bold text-[#A89F9E]">ACSC Settlement Rate</span>
          <div className="text-2xl font-black text-emerald-400 mt-1 flex items-center space-x-1.5">
            <CheckCircle2 className="w-5 h-5 text-emerald-400" />
            <span>{successRate}%</span>
          </div>
          <span className="text-[10px] text-stone-400 font-medium">
            {stats ? (Number(stats.successCount) || 0).toLocaleString() : 0} Completed Traces
          </span>
        </div>

        <div className="rounded-2xl luxury-glass p-4 honeycomb-card">
          <span className="text-[10px] uppercase font-bold text-[#A89F9E]">Failed / Rejected</span>
          <div className="text-2xl font-black text-rose-400 mt-1 flex items-center space-x-1.5">
            <AlertOctagon className="w-5 h-5 text-rose-400" />
            <span>{stats ? (Number(stats.failedCount) || 0).toLocaleString() : 0}</span>
          </div>
          <span className="text-[10px] text-stone-400 font-medium">RJCT or Timeout Events</span>
        </div>

        <div className="rounded-2xl luxury-glass p-4 honeycomb-card">
          <span className="text-[10px] uppercase font-bold text-[#A89F9E]">Average Hop Latency</span>
          <div className="text-2xl font-black text-[#FDE047] mt-1 flex items-center space-x-1.5">
            <Clock className="w-5 h-5 text-[#D4AF37]" />
            <span>{stats ? stats.averageLatencyMs : 0} ms</span>
          </div>
          <span className="text-[10px] text-stone-400 font-medium">
            {stats ? (Number(stats.activeHops) || 0).toLocaleString() : 0} Active Node Hops
          </span>
        </div>
      </div>

      {/* Filter and Search Bar */}
      <div className="rounded-2xl luxury-glass p-4 flex flex-col md:flex-row md:items-center justify-between gap-4">
        <form onSubmit={handleSearchSubmit} className="flex-1 flex items-center space-x-2">
          <div className="relative flex-1">
            <Search className="w-4 h-4 text-[#A89F9E] absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              placeholder="Search by Transaction ID, Account, Debtor, Bank, or Remarks..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              className="w-full pl-9 pr-4 py-2 rounded-full bg-[#120E0D] border border-[#D4AF37]/30 text-xs text-white placeholder-[#A89F9E]/50 focus:outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30"
            />
          </div>
          <button
            type="submit"
            className="px-4 py-2 rounded-full text-xs font-black btn-gold-gradient shadow-sm cursor-pointer"
          >
            Search
          </button>
          {search && (
            <button
              type="button"
              onClick={handleReset}
              className="px-3 py-2 rounded-full text-xs font-bold text-[#A89F9E] hover:text-white hover:bg-white/5 transition-all cursor-pointer"
            >
              Clear
            </button>
          )}
        </form>

        <div className="flex items-center space-x-3 text-xs">
          <span className="font-semibold text-[#A89F9E] flex items-center space-x-1">
            <Filter className="w-3.5 h-3.5 text-[#FDE047]" />
            <span>Status:</span>
          </span>
          <select
            value={status}
            onChange={(e) => setStatus(e.target.value)}
            className="px-3.5 py-1.5 rounded-full border border-[#D4AF37]/30 font-bold text-[#FDE047] bg-[#120E0D] focus:outline-none focus:border-[#FDE047] cursor-pointer"
          >
            <option value="ALL">All Statuses</option>
            <option value="SUCCESS">ACSC (Settlement Completed)</option>
            <option value="FAILED">RJCT (Rejected / Failed)</option>
            <option value="IN_PROGRESS">In Progress / Pending</option>
          </select>
        </div>
      </div>

      {/* Structured Business Ledger Table */}
      <div className="rounded-2xl luxury-glass overflow-hidden honeycomb-card">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="bg-[#120E0D]/90 text-[#FDE047] text-[11px] font-bold uppercase tracking-wider border-b border-[#D4AF37]/20">
              <tr>
                <th className="py-3 px-4">Transaction / Msg ID</th>
                <th className="py-3 px-4">Interbank Routing</th>
                <th className="py-3 px-4">Parties (Debtor &rarr; Creditor)</th>
                <th className="py-3 px-4">Settled Amount</th>
                <th className="py-3 px-4">Execution Status</th>
                <th className="py-3 px-4">Latency / Hops</th>
                <th className="py-3 px-4">Initiated</th>
                <th className="py-3 px-4 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#D4AF37]/10 text-stone-200">
              {loading ? (
                <tr>
                  <td colSpan="8" className="py-12 text-center text-[#A89F9E]">
                    <RefreshCw className="w-6 h-6 animate-spin mx-auto text-[#FDE047] mb-2" />
                    <span>Loading Business Transactions Ledger...</span>
                  </td>
                </tr>
              ) : transactions.length === 0 ? (
                <tr>
                  <td colSpan="8" className="py-12 text-center text-[#A89F9E]">
                    No transactions found matching the selected criteria.
                  </td>
                </tr>
              ) : (
                transactions.map((tx) => {
                  const isAcsc = tx.executionStatus === 'ACSC' || tx.status === 'SUCCESS';
                  const isRjct = tx.executionStatus === 'RJCT' || tx.status === 'FAILED';

                  return (
                    <tr key={tx.id || tx.transactionId} className="hover:bg-[#D4AF37]/10 transition-colors">
                      {/* Transaction & Message ID */}
                      <td className="py-3 px-4 font-mono">
                        <div className="font-bold text-[#FDE047]">{tx.transactionId}</div>
                        {tx.ipsMessageId && (
                          <div className="text-[10px] text-[#A89F9E] truncate max-w-[130px]" title={tx.ipsMessageId}>
                            {tx.ipsMessageId}
                          </div>
                        )}
                      </td>

                      {/* Interbank Routing */}
                      <td className="py-3 px-4">
                        <div className="flex items-center space-x-1.5 font-mono text-[11px]">
                          <span className="px-2 py-0.5 rounded bg-[#120E0D] font-bold text-stone-200 border border-[#D4AF37]/20">
                            {tx.senderBank || 'CBETETAA'}
                          </span>
                          <ArrowRight className="w-3 h-3 text-[#D4AF37]" />
                          <span className="px-2 py-0.5 rounded bg-[#D4AF37]/15 font-bold text-[#FDE047] border border-[#D4AF37]/30">
                            {tx.receiverBank || 'NIBIETAA'}
                          </span>
                        </div>
                      </td>

                      {/* Parties (Debtor & Creditor) */}
                      <td className="py-3 px-4">
                        <div className="text-[11px]">
                          <div className="font-semibold text-white">
                            {tx.debtorName || 'Sender'} &rarr; {tx.creditorName || 'Receiver'}
                          </div>
                          <div className="font-mono text-[10px] text-[#A89F9E]">
                            {tx.sourceAccount || 'N/A'} &rarr; {tx.destinationAccount || 'N/A'}
                          </div>
                        </div>
                      </td>

                      {/* Settled Amount */}
                      <td className="py-3 px-4">
                        <span className="font-bold text-white text-sm">
                          {tx.amount ? Number(tx.amount).toLocaleString(undefined, { minimumFractionDigits: 2 }) : '0.00'}
                        </span>
                        <span className="text-[10px] font-semibold text-[#FDE047] ml-1">
                          {tx.currency || 'ETB'}
                        </span>
                      </td>

                      {/* Execution Status Badge */}
                      <td className="py-3 px-4">
                        {isAcsc ? (
                          <span className="inline-flex items-center space-x-1 px-2.5 py-1 rounded-full text-[11px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30 shadow-[0_0_8px_rgba(16,185,129,0.25)]">
                            <CheckCircle2 className="w-3.5 h-3.5 text-emerald-400" />
                            <span>ACSC (Settled)</span>
                          </span>
                        ) : isRjct ? (
                          <span className="inline-flex items-center space-x-1 px-2.5 py-1 rounded-full text-[11px] font-bold bg-rose-500/15 text-rose-300 border border-rose-500/30">
                            <AlertOctagon className="w-3.5 h-3.5 text-rose-400" />
                            <span>RJCT (Rejected)</span>
                          </span>
                        ) : (
                          <span className="inline-flex items-center space-x-1 px-2.5 py-1 rounded-full text-[11px] font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">
                            <Clock className="w-3.5 h-3.5 text-amber-400" />
                            <span>{tx.executionStatus || tx.status}</span>
                          </span>
                        )}
                      </td>

                      {/* Latency & Hops */}
                      <td className="py-3 px-4">
                        <div className="font-semibold text-white">{tx.totalLatencyMs || 0} ms</div>
                        <div className="text-[10px] text-[#A89F9E] flex items-center space-x-1">
                          <Layers className="w-3 h-3 text-[#D4AF37]" />
                          <span>{tx.hops?.length || tx.hopCount || 0} Hops</span>
                        </div>
                      </td>

                      {/* Initiated Timestamp */}
                      <td className="py-3 px-4 font-mono text-[11px] text-[#A89F9E]">
                        {tx.startTime ? tx.startTime.replace('T', ' ').substring(0, 19) : 'N/A'}
                      </td>

                      {/* Actions */}
                      <td className="py-3 px-4 text-right space-x-1.5 whitespace-nowrap">
                        <button
                          onClick={() => onSelectTx(tx.transactionId)}
                          className="px-3 py-1 rounded-full text-[11px] font-black btn-gold-gradient shadow-xs cursor-pointer"
                          title="Inspect End-to-End Hop Flow"
                        >
                          Trace
                        </button>
                        <button
                          onClick={() => onViewLogs(tx.transactionId)}
                          className="px-3 py-1 rounded-full text-[11px] font-bold bg-[#120E0D] hover:bg-[#1A1210] text-stone-200 hover:text-white border border-[#D4AF37]/30 transition-all cursor-pointer"
                          title="View Correlated System Logs"
                        >
                          Logs
                        </button>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>

        {/* Pagination */}
        {totalPages > 1 && (
          <div className="p-3.5 border-t border-[#D4AF37]/20 bg-[#120E0D]/80 flex items-center justify-between text-xs text-[#A89F9E]">
            <span className="font-medium">
              Showing page <strong className="text-white">{currentPage + 1}</strong> of <strong className="text-white">{totalPages}</strong> ({(Number(totalItems) || 0).toLocaleString()} total transactions)
            </span>
            <div className="flex items-center space-x-2">
              <button
                onClick={() => fetchTransactions(currentPage - 1, search, status)}
                disabled={currentPage === 0 || loading}
                className="px-3.5 py-1 rounded-full border border-[#D4AF37]/30 bg-[#1A1210] font-bold text-stone-200 disabled:opacity-30 hover:border-[#D4AF37] cursor-pointer"
              >
                Previous
              </button>
              <button
                onClick={() => fetchTransactions(currentPage + 1, search, status)}
                disabled={currentPage >= totalPages - 1 || loading}
                className="px-3.5 py-1 rounded-full border border-[#D4AF37]/30 bg-[#1A1210] font-bold text-stone-200 disabled:opacity-30 hover:border-[#D4AF37] cursor-pointer"
              >
                Next
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
