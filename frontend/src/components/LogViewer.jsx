import React, { useState } from 'react';
import { 
  Search, Filter, KeyRound, Eye, ChevronLeft, ChevronRight, Layers, 
  AlertCircle, Radio, Clock, ShieldCheck, X, Copy, Check, FileText, 
  Terminal, Server, Download 
} from 'lucide-react';
import { logsApi } from '../api/client';

export default function LogViewer({
  logs = [],
  totalItems = 0,
  totalPages = 1,
  currentPage = 0,
  onPageChange = () => {},
  filters = {},
  onFilterChange = () => {},
  onSelectTx = () => {},
  loading = false
}) {
  const [selectedLog, setSelectedLog] = useState(null);
  const [copiedMessage, setCopiedMessage] = useState(false);
  const [copiedJson, setCopiedJson] = useState(false);
  const [unmaskTarget, setUnmaskTarget] = useState(null);
  const [justification, setJustification] = useState('');
  const [unmaskedData, setUnmaskedData] = useState(null);
  const [unmaskLoading, setUnmaskLoading] = useState(false);
  const [exporting, setExporting] = useState(false);

  const safeLogs = Array.isArray(logs) ? logs : [];

  const getLevelBadge = (level) => {
    switch (level) {
      case 'CRITICAL':
        return <span className="px-2 py-0.5 rounded-full text-[10px] font-black bg-red-500/20 text-red-300 border border-red-500/40 animate-pulse shadow-[0_0_10px_rgba(239,68,68,0.4)]">CRITICAL</span>;
      case 'ERROR':
        return <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-rose-500/15 text-rose-300 border border-rose-500/30">ERROR</span>;
      case 'WARN':
        return <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">WARN</span>;
      default:
        return <span className="px-2 py-0.5 rounded-full text-[10px] font-semibold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">INFO</span>;
    }
  };

  const getServerBadge = (server) => {
    return (
      <span className="px-2 py-0.5 rounded-full text-[10px] font-mono font-bold bg-[#120E0D] border border-[#D4AF37]/35 text-[#FDE047]">
        {server || 'Unknown Node'}
      </span>
    );
  };

  const handleCopy = (text, type) => {
    if (!text) return;
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text);
      } else {
        const textArea = document.createElement("textarea");
        textArea.value = text;
        document.body.appendChild(textArea);
        textArea.select();
        document.execCommand('copy');
        document.body.removeChild(textArea);
      }
    } catch (e) {
      console.error("Clipboard copy error", e);
    }
    if (type === 'message') {
      setCopiedMessage(true);
      setTimeout(() => setCopiedMessage(false), 2000);
    } else if (type === 'json') {
      setCopiedJson(true);
      setTimeout(() => setCopiedJson(false), 2000);
    }
  };

  const handleOpenUnmask = (logEntry) => {
    setUnmaskTarget(logEntry);
    setJustification('');
    setUnmaskedData(null);
  };

  const handleConfirmUnmask = async () => {
    if (!unmaskTarget) return;
    setUnmaskLoading(true);
    try {
      const res = await logsApi.unmask(unmaskTarget.id, justification || 'Compliance investigation');
      setUnmaskedData(res.data);
    } catch (err) {
      alert('Failed to unmask customer PII: ' + (err.response?.data?.message || err.message));
    } finally {
      setUnmaskLoading(false);
    }
  };

  const handleExportCSV = async () => {
    try {
      setExporting(true);
      let logsToExport = safeLogs;
      
      // Attempt to fetch currently filtered logs (up to 100 records) or fall back to safeLogs
      try {
        const params = { page: 0, size: 100 };
        if (filters?.mode === 'ONLINE') params.isOnline = true;
        else if (filters?.mode === 'HISTORY') params.isOnline = false;
        if (filters?.serverName && filters?.serverName !== 'ALL') params.serverName = filters?.serverName;
        if (filters?.logLevel && filters?.logLevel !== 'ALL') params.logLevel = filters?.logLevel;
        if (filters?.search) params.search = filters?.search;
        if (filters?.businessOnly) params.businessOnly = true;

        const res = await logsApi.getLogs(params);
        if (res?.data?.logs && Array.isArray(res.data.logs) && res.data.logs.length > 0) {
          logsToExport = res.data.logs;
        }
      } catch (err) {
        console.warn('Falling back to displayed logs for CSV export:', err);
      }

      if (!logsToExport || logsToExport.length === 0) {
        alert('No logs available to export.');
        setExporting(false);
        return;
      }

      const headers = ['Timestamp', 'Level', 'Source', 'Service', 'Transaction ID', 'Customer Info (PII)', 'Status', 'Message'];
      
      const csvRows = [
        headers.join(','),
        ...logsToExport.map(log => {
          const timestamp = log.timestamp ? `"${String(log.timestamp).replace('T', ' ').substring(0, 23)}"` : '""';
          const level = `"${(log.logLevel || 'INFO').replace(/"/g, '""')}"`;
          const source = `"${(log.serverName || 'Unknown').replace(/"/g, '""')}"`;
          const service = `"${(log.serviceName || 'Default').replace(/"/g, '""')}"`;
          const txId = `"${(log.transactionId || 'N/A').replace(/"/g, '""')}"`;
          const pii = `"${(log.customerPhone || 'Masked').replace(/"/g, '""')}"`;
          const status = `"${(log.isOnline ? 'Online' : 'Historical').replace(/"/g, '""')}"`;
          const message = `"${(log.message || '').replace(/"/g, '""').replace(/\r?\n/g, ' ')}"`;
          
          return [timestamp, level, source, service, txId, pii, status, message].join(',');
        })
      ];

      const csvContent = "data:text/csv;charset=utf-8,\uFEFF" + encodeURIComponent(csvRows.join('\r\n'));
      const downloadAnchor = document.createElement('a');
      downloadAnchor.setAttribute('href', csvContent);
      downloadAnchor.setAttribute('download', 'nib_monitor_logs.csv');
      document.body.appendChild(downloadAnchor);
      downloadAnchor.click();
      document.body.removeChild(downloadAnchor);
    } catch (e) {
      console.error('Failed to export CSV:', e);
      alert('Error exporting CSV: ' + e.message);
    } finally {
      setExporting(false);
    }
  };

  return (
    <div className="rounded-2xl luxury-glass overflow-hidden shadow-2xl">
      
      {/* Table Control Bar with Mode Selector & Filters */}
      <div className="p-4 border-b border-[#D4AF37]/20 bg-[#120E0D]/60 flex flex-wrap items-center justify-between gap-3">
        
        {/* Left: Mode Selector Dropdown & Business Only Toggle */}
        <div className="flex flex-wrap items-center gap-3">
          <div className="flex items-center space-x-2">
            <label className="text-xs font-bold text-white uppercase tracking-wider">Mode:</label>
            <div className="relative">
              <select
                value={filters?.mode || 'ALL'}
                onChange={(e) => onFilterChange('mode', e.target.value)}
                className="bg-[#120E0D] border-2 border-[#D4AF37] text-xs font-bold text-[#FDE047] rounded-xl px-3 py-1.5 outline-none cursor-pointer hover:bg-[#1A1210] shadow-sm focus:ring-2 focus:ring-[#D4AF37]/30"
              >
                <option value="ALL">All Modes</option>
                <option value="ONLINE">🔴 Online (Live Active)</option>
                <option value="HISTORY">⏱️ History (Past Logs)</option>
              </select>
            </div>
          </div>

          {/* Business Transactions Only Toggle */}
          <label className={`flex items-center space-x-2.5 cursor-pointer select-none rounded-xl px-3 py-1.5 transition-all border shadow-xs group ${
            filters?.businessOnly
              ? 'bg-gradient-to-r from-amber-400 via-yellow-500 to-amber-600 text-[#0D0A09] font-black border-[#D4AF37] shadow-[0_0_12px_rgba(212,175,55,0.4)]'
              : 'bg-[#120E0D] border-[#D4AF37]/30 hover:border-[#D4AF37]/60 text-stone-200'
          }`}>
            <input
              type="checkbox"
              checked={!!filters?.businessOnly}
              onChange={(e) => onFilterChange('businessOnly', e.target.checked)}
              className="sr-only peer"
            />
            <div className={`w-8 h-4 rounded-full transition-colors relative ${
              filters?.businessOnly ? 'bg-[#0D0A09]' : 'bg-stone-700'
            }`}>
              <div className={`w-3 h-3 bg-white rounded-full absolute top-[2px] transition-transform ${
                filters?.businessOnly ? 'translate-x-[18px]' : 'translate-x-[2px]'
              }`} />
            </div>
            <span className="text-xs font-bold tracking-tight flex items-center space-x-1.5">
              <span>Business Transactions Only</span>
              {filters?.businessOnly && (
                <span className="inline-block w-2 h-2 rounded-full bg-[#0D0A09] animate-pulse"></span>
              )}
            </span>
          </label>
        </div>

        {/* Filters Group */}
        <div className="flex flex-wrap items-center gap-2.5">
          {/* Server Filter */}
          <div className="flex items-center space-x-1.5">
            <span className="text-xs font-semibold text-[#A89F9E]">Server:</span>
            <select
              value={filters?.serverName || 'ALL'}
              onChange={(e) => onFilterChange('serverName', e.target.value)}
              className="bg-[#120E0D] border border-[#D4AF37]/30 text-xs font-medium text-stone-200 rounded-xl px-2.5 py-1.5 outline-none hover:border-[#D4AF37]/60 focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all cursor-pointer"
            >
              <option value="ALL">All Servers (4 Nodes)</option>
              <option value="nib-superapp-srv01">nib-superapp-srv01</option>
              <option value="nib-wso2-esb01">nib-wso2-esb01</option>
              <option value="nib-t24-core01">nib-t24-core01</option>
              <option value="nib-ethswitch-gw01">nib-ethswitch-gw01</option>
            </select>
          </div>

          {/* Level Filter */}
          <div className="flex items-center space-x-1.5">
            <span className="text-xs font-semibold text-[#A89F9E]">Level:</span>
            <select
              value={filters?.logLevel || 'ALL'}
              onChange={(e) => onFilterChange('logLevel', e.target.value)}
              className="bg-[#120E0D] border border-[#D4AF37]/30 text-xs font-medium text-stone-200 rounded-xl px-2.5 py-1.5 outline-none hover:border-[#D4AF37]/60 focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all cursor-pointer"
            >
              <option value="ALL">All Levels</option>
              <option value="INFO">INFO</option>
              <option value="WARN">WARN</option>
              <option value="ERROR">ERROR</option>
              <option value="CRITICAL">CRITICAL</option>
            </select>
          </div>

          {/* Search Box */}
          <div className="relative">
            <Search className="w-3.5 h-3.5 absolute left-2.5 top-1/2 -translate-y-1/2 text-[#A89F9E]" />
            <input
              type="text"
              placeholder="Search logs / TxID..."
              value={filters?.search || ''}
              onChange={(e) => onFilterChange('search', e.target.value)}
              className="bg-[#120E0D] border border-[#D4AF37]/30 text-xs text-white placeholder-[#A89F9E]/50 pl-8 pr-3 py-1.5 rounded-xl outline-none w-44 sm:w-56 focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all"
            />
          </div>

          {/* Export CSV Button */}
          <button
            onClick={handleExportCSV}
            disabled={exporting || safeLogs.length === 0}
            title="Download currently filtered logs as CSV"
            className="flex items-center space-x-1.5 px-3 py-1.5 rounded-xl bg-gradient-to-r from-amber-400/20 via-yellow-500/20 to-amber-600/20 hover:from-amber-400/30 hover:via-yellow-500/30 hover:to-amber-600/30 text-[#FDE047] border border-[#D4AF37]/50 shadow-sm hover:shadow-[0_0_12px_rgba(212,175,55,0.25)] transition-all text-xs font-bold cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed shrink-0"
          >
            {exporting ? (
              <div className="w-3.5 h-3.5 border-2 border-[#FDE047] border-t-transparent rounded-full animate-spin" />
            ) : (
              <Download className="w-3.5 h-3.5 text-[#FDE047]" />
            )}
            <span>Export CSV</span>
          </button>
        </div>

      </div>

      {/* Main Table */}
      <div className="overflow-x-auto">
        <table className="w-full text-left text-xs text-stone-200">
          <thead className="bg-[#120E0D]/90 text-[#A89F9E] uppercase text-[10px] tracking-wider border-b border-[#D4AF37]/20">
            <tr>
              <th className="py-3.5 px-4 font-bold">Timestamp</th>
              <th className="py-3.5 px-3 font-bold">Level</th>
              <th className="py-3.5 px-3 font-bold">Server Origin</th>
              <th className="py-3.5 px-3 font-bold">Service</th>
              <th className="py-3.5 px-3 font-bold">Transaction ID</th>
              <th className="py-3.5 px-3 font-bold">Customer Info (PII)</th>
              <th className="py-3.5 px-4 font-bold">Message Payload (Click to Inspect)</th>
              <th className="py-3.5 px-3 font-bold text-center">Mode</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-[#D4AF37]/10 font-sans">
            {loading ? (
              <tr>
                <td colSpan="8" className="text-center py-12 text-[#A89F9E]">
                  <div className="flex items-center justify-center space-x-2">
                    <div className="w-5 h-5 border-2 border-[#D4AF37] border-t-transparent rounded-full animate-spin"></div>
                    <span className="font-semibold text-stone-200">Loading banking logs and telemetry...</span>
                  </div>
                </td>
              </tr>
            ) : safeLogs.length === 0 ? (
              <tr>
                <td colSpan="8" className="text-center py-12 text-[#A89F9E] font-medium">
                  No matching log entries found for the selected filter criteria.
                </td>
              </tr>
            ) : (
              safeLogs.map((log) => (
                <tr 
                  key={log.id} 
                  onClick={() => setSelectedLog(log)}
                  className="hover:bg-[#D4AF37]/10 transition-colors cursor-pointer group"
                  title="Click row to open comprehensive Log Detail Modal"
                >
                  {/* Timestamp */}
                  <td className="py-3 px-4 font-mono text-[11px] text-[#A89F9E] whitespace-nowrap">
                    {log.timestamp ? String(log.timestamp).replace('T', ' ').substring(0, 23) : 'N/A'}
                  </td>

                  {/* Level */}
                  <td className="py-3 px-3 whitespace-nowrap">
                    {getLevelBadge(log.logLevel)}
                  </td>

                  {/* Server Origin */}
                  <td className="py-3 px-3 whitespace-nowrap">
                    {getServerBadge(log.serverName)}
                  </td>

                  {/* Service */}
                  <td className="py-3 px-3 font-semibold text-white whitespace-nowrap">
                    {log.serviceName}
                  </td>

                  {/* Transaction ID */}
                  <td className="py-3 px-3 whitespace-nowrap">
                    {log.transactionId ? (
                      <button
                        onClick={(e) => {
                          e.stopPropagation();
                          onSelectTx(log.transactionId);
                        }}
                        className="text-[#FDE047] hover:text-white hover:underline font-mono font-bold flex items-center space-x-1 group/tx"
                        title="Click to trace multi-hop journey"
                      >
                        <Layers className="w-3.5 h-3.5 text-[#D4AF37]" />
                        <span>{log.transactionId}</span>
                      </button>
                    ) : (
                      <span className="text-[#A89F9E] text-[11px] italic">System Log</span>
                    )}
                  </td>

                  {/* Customer Info (PII) */}
                  <td className="py-3 px-3 whitespace-nowrap">
                    {log.phoneNumber || log.accountNumber ? (
                      <div className="flex items-center space-x-2">
                        <div className="font-mono text-[11px] text-stone-300">
                          {log.accountNumber && <div>Acc: {log.accountNumber}</div>}
                          {log.phoneNumber && <div className="text-[10px] text-[#A89F9E]">Ph: {log.phoneNumber}</div>}
                        </div>
                        <button
                          onClick={(e) => {
                            e.stopPropagation();
                            handleOpenUnmask(log);
                          }}
                          title="Unmask PII (Authorized Audit Recorded)"
                          className="p-1 rounded-full bg-[#D4AF37]/15 hover:bg-[#D4AF37]/30 text-[#FDE047] border border-[#D4AF37]/35 transition-all shadow-sm cursor-pointer"
                        >
                          <KeyRound className="w-3 h-3" />
                        </button>
                      </div>
                    ) : (
                      <span className="text-[#A89F9E] text-[11px]">N/A (Infra)</span>
                    )}
                  </td>

                  {/* Message (Clickable preview) */}
                  <td className="py-3 px-4 max-w-md">
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-stone-200 font-medium truncate" title={log.message}>
                        {log.message}
                      </span>
                      <span className="text-[10px] text-[#FDE047] font-bold opacity-0 group-hover:opacity-100 transition-opacity shrink-0 bg-[#D4AF37]/20 border border-[#D4AF37]/40 px-1.5 py-0.5 rounded flex items-center space-x-1 shadow-[0_0_8px_rgba(212,175,55,0.3)]">
                        <Eye className="w-3 h-3 text-[#FDE047]" />
                        <span>View</span>
                      </span>
                    </div>
                    {log.exceptionDetails && (
                      <div className="text-[10px] font-mono text-rose-400 truncate mt-0.5">
                        {log.exceptionDetails}
                      </div>
                    )}
                  </td>

                  {/* Mode Indicator */}
                  <td className="py-3 px-3 text-center whitespace-nowrap">
                    {log.isOnline ? (
                      <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[9px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">
                        <Radio className="w-2.5 h-2.5 mr-1 text-emerald-400 animate-pulse" />
                        ONLINE
                      </span>
                    ) : (
                      <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[9px] font-medium bg-[#120E0D] text-[#A89F9E] border border-[#D4AF37]/20">
                        <Clock className="w-2.5 h-2.5 mr-1" />
                        HISTORY
                      </span>
                    )}
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      {/* Pagination Footer */}
      <div className="p-3.5 bg-[#120E0D]/80 border-t border-[#D4AF37]/20 flex items-center justify-between text-xs text-[#A89F9E]">
        <div>
          Showing page <span className="font-bold text-white">{currentPage + 1}</span> of{' '}
          <span className="font-bold text-white">{totalPages || 1}</span> ({(Number(totalItems) || 0).toLocaleString()} total logs)
        </div>

        <div className="flex items-center space-x-1.5">
          <button
            onClick={() => onPageChange(Math.max(0, currentPage - 1))}
            disabled={currentPage === 0}
            className="px-3 py-1.5 rounded-full bg-[#1A1210] border border-[#D4AF37]/30 hover:border-[#D4AF37] text-stone-200 hover:text-white disabled:opacity-30 transition-all font-semibold shadow-sm flex items-center space-x-1 cursor-pointer disabled:cursor-not-allowed"
          >
            <ChevronLeft className="w-3.5 h-3.5" />
            <span>Prev</span>
          </button>

          <span className="px-2 text-xs font-mono font-bold text-[#FDE047]">
            {currentPage + 1} / {totalPages || 1}
          </span>

          <button
            onClick={() => onPageChange(currentPage + 1)}
            disabled={currentPage >= totalPages - 1}
            className="px-3 py-1.5 rounded-full bg-[#1A1210] border border-[#D4AF37]/30 hover:border-[#D4AF37] text-stone-200 hover:text-white disabled:opacity-30 transition-all font-semibold shadow-sm flex items-center space-x-1 cursor-pointer disabled:cursor-not-allowed"
          >
            <span>Next</span>
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>

      {/* Comprehensive Log Detail Modal */}
      {selectedLog && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-md animate-fadeIn">
          <div className="rounded-3xl luxury-glass border border-[#D4AF37]/40 w-full max-w-3xl max-h-[90vh] overflow-hidden shadow-2xl honeycomb-card flex flex-col">
            
            {/* Modal Header */}
            <div className="p-5 border-b border-[#D4AF37]/25 flex items-center justify-between bg-[#120E0D] text-white">
              <div className="flex items-center space-x-3">
                <div className="p-2.5 rounded-2xl bg-gradient-to-br from-amber-400 via-yellow-500 to-amber-600 text-[#0D0A09] shadow-[0_0_15px_rgba(212,175,55,0.4)]">
                  <Terminal className="w-5 h-5 text-[#0D0A09]" />
                </div>
                <div>
                  <div className="flex items-center space-x-2">
                    <h2 className="text-base font-black text-white tracking-wide">
                      Log Telemetry Inspection
                    </h2>
                    <span className="text-xs font-mono font-bold text-[#FDE047] bg-[#D4AF37]/20 px-2 py-0.5 rounded-full border border-[#D4AF37]/40">
                      ID #{selectedLog.id}
                    </span>
                    {getLevelBadge(selectedLog.logLevel)}
                  </div>
                  <p className="text-[11px] text-[#A89F9E] mt-0.5">
                    Exact event breakdown, server origin attribution, and untruncated payload
                  </p>
                </div>
              </div>

              <button
                onClick={() => setSelectedLog(null)}
                className="p-1.5 rounded-full text-[#A89F9E] hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            {/* Modal Scrollable Body */}
            <div className="p-6 space-y-5 overflow-y-auto flex-1 bg-[#1A1210]/95">
              
              {/* Core Telemetry Attributes Grid */}
              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
                {/* Timestamp */}
                <div className="p-3 bg-[#120E0D]/90 rounded-2xl border border-[#D4AF37]/20 space-y-1">
                  <span className="text-[10px] font-bold text-[#A89F9E] uppercase tracking-wider flex items-center space-x-1">
                    <Clock className="w-3 h-3 text-[#D4AF37]" />
                    <span>Exact Timestamp</span>
                  </span>
                  <div className="text-xs font-mono font-bold text-white">
                    {selectedLog.timestamp ? String(selectedLog.timestamp).replace('T', ' ').substring(0, 23) : 'N/A'}
                  </div>
                </div>

                {/* Server Origin & IP */}
                <div className="p-3 bg-[#120E0D]/90 rounded-2xl border border-[#D4AF37]/20 space-y-1">
                  <span className="text-[10px] font-bold text-[#A89F9E] uppercase tracking-wider flex items-center space-x-1">
                    <Server className="w-3 h-3 text-[#D4AF37]" />
                    <span>Server & Node IP</span>
                  </span>
                  <div className="flex items-center space-x-1.5">
                    {getServerBadge(selectedLog.serverName)}
                    <span className="text-[11px] font-mono text-[#A89F9E]">{selectedLog.serverIp || '10.1.10.21'}</span>
                  </div>
                </div>

                {/* Service Namespace */}
                <div className="p-3 bg-[#120E0D]/90 rounded-2xl border border-[#D4AF37]/20 space-y-1">
                  <span className="text-[10px] font-bold text-[#A89F9E] uppercase tracking-wider">Service Namespace</span>
                  <div className="text-xs font-bold text-[#FDE047] font-mono truncate" title={selectedLog.serviceName}>
                    {selectedLog.serviceName || 'N/A'}
                  </div>
                </div>

                {/* Transaction / Trace ID */}
                <div className="p-3 bg-[#120E0D]/90 rounded-2xl border border-[#D4AF37]/20 space-y-1">
                  <span className="text-[10px] font-bold text-[#A89F9E] uppercase tracking-wider flex items-center space-x-1">
                    <Layers className="w-3 h-3 text-[#D4AF37]" />
                    <span>Transaction Reference</span>
                  </span>
                  <div>
                    {selectedLog.transactionId ? (
                      <button
                        onClick={() => {
                          const targetTx = selectedLog.transactionId;
                          setSelectedLog(null);
                          onSelectTx(targetTx);
                        }}
                        className="px-2.5 py-1 rounded-lg bg-[#D4AF37]/20 hover:bg-[#D4AF37] text-[#FDE047] hover:text-[#0D0A09] text-xs font-mono font-bold transition-all border border-[#D4AF37]/40 flex items-center space-x-1 cursor-pointer"
                        title="Trace end-to-end multi-hop transaction"
                      >
                        <Layers className="w-3 h-3" />
                        <span>{selectedLog.transactionId}</span>
                      </button>
                    ) : (
                      <span className="text-xs text-[#A89F9E] italic">N/A (System Event)</span>
                    )}
                  </div>
                </div>

                {/* Customer PII Protection */}
                <div className="p-3 bg-[#120E0D]/90 rounded-2xl border border-[#D4AF37]/20 space-y-1">
                  <span className="text-[10px] font-bold text-[#A89F9E] uppercase tracking-wider flex items-center space-x-1">
                    <ShieldCheck className="w-3 h-3 text-emerald-400" />
                    <span>Customer PII (Masked)</span>
                  </span>
                  <div className="flex items-center justify-between text-xs font-mono">
                    <div>
                      {selectedLog.accountNumber && <div>Acc: <span className="font-bold text-white">{selectedLog.accountNumber}</span></div>}
                      {selectedLog.phoneNumber && <div className="text-[10px] text-[#A89F9E]">Ph: <span className="font-bold text-white">{selectedLog.phoneNumber}</span></div>}
                      {!selectedLog.accountNumber && !selectedLog.phoneNumber && (
                        <span className="text-[#A89F9E] italic text-[11px]">No Customer Data</span>
                      )}
                    </div>
                    {(selectedLog.accountNumber || selectedLog.phoneNumber) && (
                      <button
                        onClick={() => {
                          handleOpenUnmask(selectedLog);
                        }}
                        className="p-1 rounded-lg bg-[#D4AF37]/20 hover:bg-[#D4AF37] text-[#FDE047] hover:text-[#0D0A09] border border-[#D4AF37]/40 text-[10px] font-bold flex items-center space-x-1 transition-all cursor-pointer"
                        title="Audit-logged unmasking"
                      >
                        <KeyRound className="w-3 h-3" />
                        <span>Unmask</span>
                      </button>
                    )}
                  </div>
                </div>

                {/* Mode & Ingestion Status */}
                <div className="p-3 bg-[#120E0D]/90 rounded-2xl border border-[#D4AF37]/20 space-y-1">
                  <span className="text-[10px] font-bold text-[#A89F9E] uppercase tracking-wider">Stream Origin Mode</span>
                  <div>
                    {selectedLog.isOnline ? (
                      <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">
                        <Radio className="w-2.5 h-2.5 mr-1 text-emerald-400 animate-pulse" />
                        LIVE ONLINE
                      </span>
                    ) : (
                      <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[10px] font-medium bg-[#120E0D] text-[#A89F9E] border border-[#D4AF37]/20">
                        <Clock className="w-2.5 h-2.5 mr-1" />
                        HISTORICAL BATCH
                      </span>
                    )}
                  </div>
                </div>
              </div>

              {/* Full Untruncated Message Payload */}
              <div className="space-y-2">
                <div className="flex items-center justify-between">
                  <h4 className="text-xs font-bold text-white uppercase tracking-wider flex items-center space-x-1.5">
                    <FileText className="w-3.5 h-3.5 text-[#FDE047]" />
                    <span>Full Untruncated Message Payload</span>
                  </h4>
                  <button
                    onClick={() => handleCopy(selectedLog.message, 'message')}
                    className="px-3.5 py-1.5 rounded-full btn-gold-gradient text-xs font-bold flex items-center space-x-1.5 cursor-pointer shadow-md"
                  >
                    {copiedMessage ? (
                      <>
                        <Check className="w-3.5 h-3.5 text-[#0D0A09]" />
                        <span>Copied to Clipboard!</span>
                      </>
                    ) : (
                      <>
                        <Copy className="w-3.5 h-3.5" />
                        <span>Copy Message</span>
                      </>
                    )}
                  </button>
                </div>

                <div className="bg-[#0D0A09] text-emerald-300 font-mono text-xs p-4 rounded-2xl max-h-60 overflow-y-auto whitespace-pre-wrap break-all shadow-inner border border-[#D4AF37]/25 select-all leading-relaxed">
                  {selectedLog.message}
                </div>
              </div>

              {/* Exception / Stack Trace Details (If Present) */}
              {selectedLog.exceptionDetails && (
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <h4 className="text-xs font-bold text-rose-400 uppercase tracking-wider flex items-center space-x-1.5">
                      <AlertCircle className="w-3.5 h-3.5 text-rose-400" />
                      <span>Exception & Error Stack Telemetry</span>
                    </h4>
                    <button
                      onClick={() => handleCopy(selectedLog.exceptionDetails, 'message')}
                      className="px-2.5 py-1 rounded-lg bg-rose-500/20 hover:bg-rose-500/30 text-rose-300 text-xs font-semibold flex items-center space-x-1 border border-rose-500/30 transition-all cursor-pointer"
                    >
                      <Copy className="w-3 h-3" />
                      <span>Copy Trace</span>
                    </button>
                  </div>
                  <div className="bg-rose-950/40 text-rose-200 font-mono text-xs p-4 rounded-2xl max-h-48 overflow-y-auto whitespace-pre-wrap break-all shadow-inner border border-rose-800/40 select-all">
                    {selectedLog.exceptionDetails}
                  </div>
                </div>
              )}

              {/* Raw Wire Log (If present and different from message) */}
              {selectedLog.rawLog && selectedLog.rawLog !== selectedLog.message && (
                <div className="space-y-2">
                  <h4 className="text-xs font-bold text-[#A89F9E] uppercase tracking-wider">
                    Raw Wire Format
                  </h4>
                  <div className="bg-[#0D0A09] text-stone-300 font-mono text-xs p-3 rounded-2xl max-h-36 overflow-y-auto whitespace-pre-wrap break-all shadow-inner border border-[#D4AF37]/20 select-all">
                    {selectedLog.rawLog}
                  </div>
                </div>
              )}

            </div>

            {/* Modal Footer */}
            <div className="p-4 border-t border-[#D4AF37]/20 bg-[#120E0D] flex flex-wrap items-center justify-between gap-3 text-xs">
              <span className="text-[#A89F9E] font-mono text-[11px]">
                Record Ref: NIB-LOG-{selectedLog.id} • Immutable Audit Entry
              </span>
              <div className="flex items-center space-x-2">
                <button
                  onClick={() => handleCopy(JSON.stringify(selectedLog, null, 2), 'json')}
                  className="px-3.5 py-1.5 rounded-full bg-[#1A1210] border border-[#D4AF37]/30 hover:border-[#D4AF37] text-stone-200 font-semibold transition-all shadow-xs flex items-center space-x-1.5 cursor-pointer"
                >
                  {copiedJson ? (
                    <>
                      <Check className="w-3.5 h-3.5 text-emerald-400" />
                      <span className="text-emerald-300">JSON Copied!</span>
                    </>
                  ) : (
                    <>
                      <Copy className="w-3.5 h-3.5 text-[#FDE047]" />
                      <span>Copy JSON</span>
                    </>
                  )}
                </button>
                <button
                  onClick={() => setSelectedLog(null)}
                  className="px-5 py-1.5 rounded-full btn-gold-gradient text-xs font-black transition-all shadow-md cursor-pointer"
                >
                  Close
                </button>
              </div>
            </div>

          </div>
        </div>
      )}

      {/* PII Unmask Compliance Modal */}
      {unmaskTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-md animate-fadeIn">
          <div className="rounded-3xl luxury-glass border border-[#D4AF37]/40 w-full max-w-lg p-6 shadow-2xl honeycomb-card">
            
            <div className="flex items-center justify-between mb-4 pb-3 border-b border-[#D4AF37]/20">
              <div className="flex items-center space-x-2">
                <ShieldCheck className="w-5 h-5 text-[#FDE047]" />
                <h3 className="font-bold text-base text-white">
                  Authorized Customer PII Inspection
                </h3>
              </div>
              <button
                onClick={() => setUnmaskTarget(null)}
                className="text-[#A89F9E] hover:text-white cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <p className="text-xs text-[#A89F9E] mb-4 leading-relaxed">
              In accordance with banking regulatory compliance and Nib Bank data privacy policy, unmasking customer credentials generates an immutable audit record containing your staff ID, timestamp, and justification.
            </p>

            {unmaskedData ? (
              <div className="p-4 rounded-2xl bg-[#120E0D] border border-[#D4AF37]/30 space-y-2 mb-4">
                <div className="text-xs font-bold text-emerald-400 flex items-center space-x-1.5 mb-2">
                  <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse"></span>
                  <span>Decrypted Identity Telemetry</span>
                </div>
                <div className="text-xs">
                  <span className="font-semibold text-[#A89F9E]">Decrypted Phone Number: </span>
                  <span className="font-mono font-bold text-white">{unmaskedData.unmaskedPhoneNumber || 'N/A'}</span>
                </div>
                <div className="text-xs">
                  <span className="font-semibold text-[#A89F9E]">Decrypted Account Number: </span>
                  <span className="font-mono font-bold text-white">{unmaskedData.unmaskedAccountNumber || 'N/A'}</span>
                </div>
                <div className="text-[11px] text-[#A89F9E] mt-2">
                  Audit Log ID: <span className="font-mono text-[#FDE047]">{unmaskedData.auditId}</span>
                </div>
              </div>
            ) : (
              <div className="space-y-3 mb-5 text-xs">
                <div>
                  <label className="block text-stone-200 font-bold mb-1">Audit Justification:</label>
                  <input
                    type="text"
                    required
                    placeholder="e.g. Fraud Investigation Ref #4928"
                    value={justification}
                    onChange={(e) => setJustification(e.target.value)}
                    className="w-full bg-[#120E0D] border border-[#D4AF37]/30 rounded-xl p-2.5 text-white outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all placeholder-[#A89F9E]/50"
                  />
                </div>
              </div>
            )}

            <div className="flex justify-end space-x-2 pt-2">
              <button
                onClick={() => setUnmaskTarget(null)}
                className="px-4 py-2 rounded-full bg-[#1A1210] hover:bg-[#120E0D] border border-[#D4AF37]/20 text-stone-300 text-xs font-bold transition-colors cursor-pointer"
              >
                Close
              </button>
              {!unmaskedData && (
                <button
                  onClick={handleConfirmUnmask}
                  disabled={unmaskLoading}
                  className="px-5 py-2 rounded-full btn-gold-gradient text-xs font-black transition-all shadow-md flex items-center space-x-1.5 cursor-pointer disabled:opacity-50"
                >
                  <KeyRound className="w-3.5 h-3.5" />
                  <span>{unmaskLoading ? 'Decrypting...' : 'Authorize Decryption'}</span>
                </button>
              )}
            </div>

          </div>
        </div>
      )}

    </div>
  );
}
