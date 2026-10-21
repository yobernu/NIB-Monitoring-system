import React, { useState, useEffect } from 'react';
import { X, CheckCircle2, AlertOctagon, Clock, ArrowRight, Layers, DollarSign, Building, FileText, ChevronRight, ListFilter } from 'lucide-react';
import { transactionsApi } from '../api/client';

export default function TransactionModal({ trace, onClose, onViewCorrelatedLogs }) {
  if (!trace) return null;

  const isSuccess = trace.status === 'SUCCESS' || trace.executionStatus === 'ACSC';
  const [correlatedLogs, setCorrelatedLogs] = useState([]);
  const [loadingLogs, setLoadingLogs] = useState(false);
  const [showLogs, setShowLogs] = useState(false);

  useEffect(() => {
    if (trace && trace.transactionId) {
      setLoadingLogs(true);
      transactionsApi.getCorrelatedLogs(trace.transactionId)
        .then(res => setCorrelatedLogs(res.data || []))
        .catch(err => console.error("Failed to load correlated logs", err))
        .finally(() => setLoadingLogs(false));
    }
  }, [trace]);

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-md animate-fadeIn">
      <div className="rounded-3xl luxury-glass border border-[#D4AF37]/40 w-full max-w-4xl max-h-[90vh] overflow-y-auto shadow-2xl honeycomb-card">
        
        {/* Modal Header */}
        <div className="p-5 border-b border-[#D4AF37]/25 flex items-center justify-between bg-[#120E0D]">
          <div className="flex items-center space-x-3">
            <div className={`p-2.5 rounded-2xl ${isSuccess ? 'bg-emerald-500/20 text-emerald-400 border border-emerald-500/30' : 'bg-rose-500/20 text-rose-400 border border-rose-500/30'}`}>
              {isSuccess ? <CheckCircle2 className="w-6 h-6" /> : <AlertOctagon className="w-6 h-6" />}
            </div>
            <div>
              <div className="flex items-center space-x-2">
                <h2 className="text-lg font-black text-white tracking-wide">{trace.transactionId}</h2>
                <span className={`px-2.5 py-0.5 rounded-full text-xs font-bold ${
                  isSuccess
                    ? 'bg-emerald-500/15 text-emerald-300 border border-emerald-500/30'
                    : 'bg-rose-500/15 text-rose-300 border border-rose-500/30'
                }`}>
                  {trace.executionStatus || trace.status}
                </span>
                {trace.executionStatus === 'ACSC' && (
                  <span className="text-[10px] px-2 py-0.5 rounded-full bg-[#D4AF37]/20 text-[#FDE047] font-bold border border-[#D4AF37]/40 shadow-[0_0_8px_rgba(212,175,55,0.3)]">
                    ISO 20022 Settlement Completed
                  </span>
                )}
              </div>
              <p className="text-xs text-[#A89F9E]">Multi-Hop Banking Transaction Correlation Trace</p>
            </div>
          </div>

          <button
            onClick={onClose}
            className="p-1.5 rounded-full text-[#A89F9E] hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Overview Metric Cards */}
        <div className="p-5 grid grid-cols-2 sm:grid-cols-4 gap-3 bg-[#120E0D]/60 border-b border-[#D4AF37]/20">
          <div className="p-3 rounded-2xl bg-[#120E0D] border border-[#D4AF37]/25 shadow-sm">
            <span className="text-[10px] uppercase font-bold text-[#A89F9E]">Total Latency</span>
            <div className="text-base font-extrabold text-[#FDE047] flex items-center space-x-1 mt-0.5">
              <Clock className="w-4 h-4 text-[#D4AF37]" />
              <span>{trace.totalLatencyMs || 0} ms</span>
            </div>
          </div>

          <div className="p-3 rounded-2xl bg-[#120E0D] border border-[#D4AF37]/25 shadow-sm">
            <span className="text-[10px] uppercase font-bold text-[#A89F9E]">Settled Amount</span>
            <div className="text-base font-extrabold text-white mt-0.5">
              {trace.amount ? `${Number(trace.amount).toLocaleString(undefined, { minimumFractionDigits: 2 })} ${trace.currency || 'ETB'}` : 'N/A'}
            </div>
          </div>

          <div className="p-3 rounded-2xl bg-[#120E0D] border border-[#D4AF37]/25 shadow-sm">
            <span className="text-[10px] uppercase font-bold text-[#A89F9E]">Channel / Protocol</span>
            <div className="text-base font-extrabold text-sky-400 mt-0.5">
              {trace.channel || 'ISO20022'}
            </div>
          </div>

          <div className="p-3 rounded-2xl bg-[#120E0D] border border-[#D4AF37]/25 shadow-sm">
            <span className="text-[10px] uppercase font-bold text-[#A89F9E]">Hop Count</span>
            <div className="text-base font-extrabold text-emerald-400 mt-0.5">
              {trace.hops?.length || 0} Hops
            </div>
          </div>
        </div>

        {/* ISO 20022 Interbank Routing & Parties Context */}
        <div className="p-5 border-b border-[#D4AF37]/20 bg-[#1A1210]/95 grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
          {/* Left Box: Parties */}
          <div className="p-3.5 rounded-2xl bg-[#120E0D] border border-[#D4AF37]/25 space-y-2">
            <div className="flex items-center space-x-2 text-white font-bold border-b border-[#D4AF37]/20 pb-1.5">
              <Building className="w-3.5 h-3.5 text-[#FDE047]" />
              <span>Parties Involved (Debtor & Creditor)</span>
            </div>
            <div className="flex justify-between items-center">
              <div>
                <span className="text-[#A89F9E] block text-[10px] font-semibold uppercase">Debtor (Sender)</span>
                <span className="font-bold text-white">{trace.debtorName || 'Account Holder'}</span>
                <span className="block font-mono text-[11px] text-[#A89F9E]">{trace.sourceAccount || 'N/A'}</span>
              </div>
              <ArrowRight className="w-4 h-4 text-[#D4AF37] mx-2" />
              <div className="text-right">
                <span className="text-[#A89F9E] block text-[10px] font-semibold uppercase">Creditor (Receiver)</span>
                <span className="font-bold text-white">{trace.creditorName || 'Beneficiary'}</span>
                <span className="block font-mono text-[11px] text-[#A89F9E]">{trace.destinationAccount || 'N/A'}</span>
              </div>
            </div>
          </div>

          {/* Right Box: Routing & Message Identifiers */}
          <div className="p-3.5 rounded-2xl bg-[#120E0D] border border-[#D4AF37]/25 space-y-2">
            <div className="flex items-center space-x-2 text-white font-bold border-b border-[#D4AF37]/20 pb-1.5">
              <FileText className="w-3.5 h-3.5 text-[#FDE047]" />
              <span>Routing & Switch Protocol</span>
            </div>
            <div className="grid grid-cols-2 gap-2">
              <div>
                <span className="text-[#A89F9E] block text-[10px] font-semibold uppercase">Interbank Route</span>
                <span className="font-mono font-bold text-[#FDE047]">
                  {trace.senderBank || 'CBETETAA'} &rarr; {trace.receiverBank || 'NIBIETAA'}
                </span>
              </div>
              <div>
                <span className="text-[#A89F9E] block text-[10px] font-semibold uppercase">IPS Message ID</span>
                <span className="font-mono text-[10px] text-stone-300 break-all">{trace.ipsMessageId || 'N/A'}</span>
              </div>
            </div>
            {trace.remarks && (
              <div className="pt-1 border-t border-[#D4AF37]/15">
                <span className="text-[#A89F9E] text-[10px] font-semibold uppercase">Remittance Remarks: </span>
                <span className="font-medium text-stone-200">{trace.remarks}</span>
              </div>
            )}
          </div>
        </div>

        {/* Multi-Hop Pipeline Timeline */}
        <div className="p-6 bg-[#1A1210]/95">
          <div className="flex items-center justify-between mb-4">
            <h3 className="text-sm font-bold text-white flex items-center space-x-2">
              <Layers className="w-4 h-4 text-[#FDE047]" />
              <span>End-to-End Multi-Hop Flow</span>
            </h3>

            <button
              onClick={() => setShowLogs(!showLogs)}
              className="px-3.5 py-1.5 rounded-full text-xs font-bold bg-[#120E0D] text-[#FDE047] hover:bg-[#1A1210] border border-[#D4AF37]/30 transition-all flex items-center space-x-1.5 shadow-sm cursor-pointer"
            >
              <ListFilter className="w-3.5 h-3.5" />
              <span>{showLogs ? 'Hide System Logs' : `Correlated Logs (${correlatedLogs.length})`}</span>
            </button>
          </div>

          {/* Collapsible Correlated Operational Logs Table */}
          {showLogs && (
            <div className="mb-6 p-4 rounded-2xl bg-[#0D0A09] text-white shadow-inner border border-[#D4AF37]/25 animate-fadeIn">
              <div className="flex items-center justify-between mb-2">
                <h4 className="text-xs font-bold uppercase tracking-wider text-[#FDE047]">
                  Underlying System Logs ({correlatedLogs.length} entries)
                </h4>
                <span className="text-[10px] text-[#A89F9E] font-mono">Filter: transactionId={trace.transactionId}</span>
              </div>

              {loadingLogs ? (
                <div className="text-center py-4 text-xs text-[#A89F9E]">Loading correlated logs...</div>
              ) : correlatedLogs.length === 0 ? (
                <div className="text-center py-4 text-xs text-[#A89F9E]">No correlated operational logs found for this transaction ID.</div>
              ) : (
                <div className="space-y-2 max-h-48 overflow-y-auto text-[11px] font-mono pr-1">
                  {correlatedLogs.map((entry) => (
                    <div key={entry.id} className="p-2 rounded-lg bg-[#120E0D] border border-[#D4AF37]/20 flex flex-col space-y-1">
                      <div className="flex items-center justify-between text-[#A89F9E] text-[10px]">
                        <span>{entry.timestamp ? entry.timestamp.replace('T', ' ') : ''} | {entry.serverName} | {entry.serviceName}</span>
                        <span className={`px-1.5 py-0.5 rounded font-bold ${
                          entry.logLevel === 'ERROR' || entry.logLevel === 'CRITICAL'
                            ? 'bg-rose-500/20 text-rose-300'
                            : 'bg-emerald-500/20 text-emerald-300'
                        }`}>
                          {entry.logLevel}
                        </span>
                      </div>
                      <div className="text-stone-200">{entry.message}</div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}

          {/* Timeline of Hops */}
          <div className="space-y-4 relative before:absolute before:inset-0 before:left-5 before:w-0.5 before:bg-[#D4AF37]/30">
            {trace.hops && trace.hops.map((hop, index) => {
              const hopSuccess = hop.status === 'SUCCESS';
              return (
                <div key={index} className="relative flex items-start space-x-4 pl-2">
                  {/* Sequence Node */}
                  <div className={`relative z-10 w-7 h-7 rounded-full flex items-center justify-center text-xs font-bold border-2 ${
                    hopSuccess
                      ? 'bg-[#120E0D] border-[#D4AF37] text-[#FDE047] shadow-[0_0_8px_rgba(212,175,55,0.4)]'
                      : 'bg-rose-950/50 border-rose-500 text-rose-300'
                  }`}>
                    {hop.hopOrder}
                  </div>

                  {/* Hop Card */}
                  <div className={`flex-1 p-4 rounded-2xl border transition-all ${
                    hopSuccess
                      ? 'bg-[#120E0D]/90 border-[#D4AF37]/25 hover:border-[#D4AF37]/50 shadow-sm'
                      : 'bg-rose-950/30 border-rose-500/40'
                  }`}>
                    <div className="flex items-center justify-between mb-1.5">
                      <div className="flex items-center space-x-2">
                        <span className="text-xs font-bold text-white">{hop.serverName}</span>
                        <span className="text-[#A89F9E] text-xs">/</span>
                        <span className="text-xs font-semibold text-[#FDE047]">{hop.serviceName}</span>
                      </div>
                      <span className={`px-2 py-0.5 rounded-full text-[10px] font-bold ${
                        hopSuccess
                          ? 'bg-emerald-500/15 text-emerald-300 border border-emerald-500/30'
                          : 'bg-rose-500/15 text-rose-300 border border-rose-500/30'
                      }`}>
                        {hop.status}
                      </span>
                    </div>

                    <div className="flex items-center space-x-4 text-[11px] text-[#A89F9E]">
                      <div>
                        Latency: <span className="font-bold text-white">{hop.latencyMs || 0}ms</span>
                      </div>
                      {hop.requestTimestamp && (
                        <div>
                          Time: <span className="font-mono text-stone-300">{hop.requestTimestamp.replace('T', ' ').substring(11, 23)}</span>
                        </div>
                      )}
                    </div>

                    {hop.errorMessage && (
                      <div className="mt-2 text-xs font-semibold text-rose-300 bg-rose-950/40 p-2 rounded-xl border border-rose-500/30">
                        {hop.errorMessage}
                      </div>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        </div>

        {/* Modal Footer */}
        <div className="p-4 border-t border-[#D4AF37]/20 bg-[#120E0D] flex items-center justify-end">
          <button
            onClick={onClose}
            className="px-5 py-2 rounded-full text-xs font-black btn-gold-gradient shadow-md cursor-pointer"
          >
            Close Trace
          </button>
        </div>
      </div>
    </div>
  );
}
