import React, { useState, useEffect } from 'react';
import { 
  Bell, Flame, AlertTriangle, CheckCircle, Mail, ShieldAlert, 
  Server, ChevronLeft, ChevronRight, RefreshCw, Search, Filter 
} from 'lucide-react';
import { alertsApi, incidentsApi } from '../api/client';

export default function AlertsViewer({ alerts: initialAlerts = [], onAlertUpdated = () => {} }) {
  const [alerts, setAlerts] = useState(Array.isArray(initialAlerts) ? initialAlerts : []);
  const [filterSeverity, setFilterSeverity] = useState('ALL');
  const [filterStatus, setFilterStatus] = useState('ALL');
  const [search, setSearch] = useState('');
  const [currentPage, setCurrentPage] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [totalItems, setTotalItems] = useState(0);
  const [loading, setLoading] = useState(false);
  const [actionLoading, setActionLoading] = useState(null);

  const fetchAlerts = async (page = 0, currentSeverity = filterSeverity, currentStatus = filterStatus, currentSearch = search) => {
    setLoading(true);
    try {
      const params = {
        page,
        size: 15,
        sortBy: 'createdAt',
        direction: 'desc'
      };

      if (currentSeverity && currentSeverity !== 'ALL') {
        params.severity = currentSeverity;
      }

      if (currentStatus === 'PENDING') {
        params.acknowledged = false;
      } else if (currentStatus === 'ACKNOWLEDGED') {
        params.acknowledged = true;
      }

      if (currentSearch && currentSearch.trim()) {
        params.search = currentSearch.trim();
      }

      const res = await alertsApi.getAlerts(params);
      if (res.data) {
        if (Array.isArray(res.data)) {
          setAlerts(res.data);
          setTotalItems(res.data.length);
          setTotalPages(Math.ceil(res.data.length / 15) || 1);
          setCurrentPage(page);
        } else {
          setAlerts(res.data.alerts || []);
          setCurrentPage(res.data.currentPage || 0);
          setTotalPages(res.data.totalPages || 1);
          setTotalItems(res.data.totalItems || 0);
        }
      }
    } catch (err) {
      console.error('Failed to fetch paginated alerts:', err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchAlerts(0, filterSeverity, filterStatus, search);
  }, [filterSeverity, filterStatus]);

  const handleSearchSubmit = (e) => {
    e.preventDefault();
    fetchAlerts(0, filterSeverity, filterStatus, search);
  };

  const handleAcknowledge = async (id) => {
    setActionLoading('ack_' + id);
    try {
      await alertsApi.acknowledge(id);
      fetchAlerts(currentPage, filterSeverity, filterStatus, search);
      if (onAlertUpdated) onAlertUpdated();
    } catch (err) {
      alert('Failed to acknowledge alert');
    } finally {
      setActionLoading(null);
    }
  };

  const handleDispatchEmail = async (id) => {
    setActionLoading('email_' + id);
    try {
      const res = await alertsApi.dispatchEmail(id);
      alert(res.data.message);
      fetchAlerts(currentPage, filterSeverity, filterStatus, search);
      if (onAlertUpdated) onAlertUpdated();
    } catch (err) {
      alert('Failed to dispatch email alert');
    } finally {
      setActionLoading(null);
    }
  };

  const handleEscalateIncident = async (alertItem) => {
    setActionLoading('inc_' + alertItem.id);
    try {
      await incidentsApi.createIncident({
        title: alertItem.title,
        serverName: alertItem.serverName,
        serviceName: alertItem.serviceName || 'BankingService',
        severity: alertItem.severity,
        summary: alertItem.description,
        alertId: alertItem.id,
        transactionId: alertItem.transactionId,
        investigationNotes: `Escalated from Alert #${alertItem.id} (${alertItem.severity})`
      });
      alert(`Alert #${alertItem.id} successfully escalated to an official ITIL Incident ticket.`);
      fetchAlerts(currentPage, filterSeverity, filterStatus, search);
      if (onAlertUpdated) onAlertUpdated();
    } catch (err) {
      alert('Failed to escalate alert to incident: ' + (err.response?.data?.message || err.message));
    } finally {
      setActionLoading(null);
    }
  };

  const safeAlerts = Array.isArray(alerts) ? alerts : [];

  return (
    <div className="rounded-2xl luxury-glass p-6 honeycomb-card">
      
      {/* Header & Filter Controls */}
      <div className="flex flex-wrap items-center justify-between gap-3 mb-6 pb-4 border-b border-[#D4AF37]/20">
        <div className="flex items-center space-x-3">
          <div className="p-3 rounded-2xl bg-[#D4AF37]/15 text-[#FDE047] border border-[#D4AF37]/30 shadow-[0_0_15px_rgba(212,175,55,0.25)]">
            <Flame className="w-6 h-6 text-[#FDE047]" />
          </div>
          <div>
            <h2 className="text-xl font-black text-white">
              Automated Incident Alerting
            </h2>
            <p className="text-xs text-[#A89F9E] mt-0.5">High-performance paginated triage & dispatch gateway</p>
          </div>
        </div>

        {/* Filter Toolbar */}
        <div className="flex flex-wrap items-center gap-2.5">
          {/* Search Box */}
          <form onSubmit={handleSearchSubmit} className="relative">
            <Search className="w-3.5 h-3.5 absolute left-2.5 top-1/2 -translate-y-1/2 text-[#A89F9E]" />
            <input
              type="text"
              placeholder="Search alerts / server..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              className="bg-[#120E0D] border border-[#D4AF37]/30 text-xs text-white placeholder-[#A89F9E]/50 pl-8 pr-3 py-1.5 rounded-xl outline-none w-44 sm:w-52 focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all"
            />
          </form>

          {/* Status Filter */}
          <div className="flex items-center space-x-1.5">
            <span className="text-xs font-semibold text-[#A89F9E]">Status:</span>
            <select
              value={filterStatus}
              onChange={(e) => setFilterStatus(e.target.value)}
              className="bg-[#120E0D] border border-[#D4AF37]/30 text-xs font-medium text-stone-200 rounded-xl px-2.5 py-1.5 outline-none hover:border-[#D4AF37]/60 focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all cursor-pointer"
            >
              <option value="ALL">All Status</option>
              <option value="PENDING">Pending Action</option>
              <option value="ACKNOWLEDGED">Acknowledged</option>
            </select>
          </div>

          {/* Severity Filter */}
          <div className="flex items-center space-x-1.5">
            <span className="text-xs font-semibold text-[#A89F9E]">Severity:</span>
            <select
              value={filterSeverity}
              onChange={(e) => setFilterSeverity(e.target.value)}
              className="bg-[#120E0D] border border-[#D4AF37]/30 text-xs font-medium text-stone-200 rounded-xl px-2.5 py-1.5 outline-none hover:border-[#D4AF37]/60 focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all cursor-pointer"
            >
              <option value="ALL">All Severities</option>
              <option value="CRITICAL">Critical</option>
              <option value="HIGH">High</option>
              <option value="MEDIUM">Medium</option>
              <option value="LOW">Low</option>
            </select>
          </div>

          {/* Manual Refresh */}
          <button
            onClick={() => fetchAlerts(currentPage, filterSeverity, filterStatus, search)}
            title="Refresh alerts"
            className="p-1.5 rounded-xl bg-[#120E0D] border border-[#D4AF37]/30 hover:border-[#D4AF37] text-[#FDE047] transition-colors cursor-pointer"
          >
            <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
        </div>
      </div>

      {/* Alerts Grid / List */}
      <div className="space-y-3.5">
        {loading ? (
          <div className="text-center py-12 text-[#A89F9E] text-xs">
            <div className="flex items-center justify-center space-x-2">
              <div className="w-5 h-5 border-2 border-[#D4AF37] border-t-transparent rounded-full animate-spin"></div>
              <span className="font-semibold text-stone-200">Loading incident alerts...</span>
            </div>
          </div>
        ) : safeAlerts.length === 0 ? (
          <div className="text-center py-12 text-[#A89F9E] text-xs font-medium">
            No active incidents matching the selected criteria.
          </div>
        ) : (
          safeAlerts.map((alert) => {
            if (!alert) return null;
            const isCrit = alert.severity === 'CRITICAL';
            const isHigh = alert.severity === 'HIGH';
            return (
              <div
                key={alert.id}
                className={`p-4 rounded-2xl border transition-all ${
                  isCrit
                    ? 'bg-rose-950/30 border-rose-500/40 shadow-[0_0_15px_rgba(244,63,94,0.15)] hover:border-rose-500/70'
                    : isHigh
                    ? 'bg-amber-950/30 border-amber-500/35 shadow-[0_0_15px_rgba(245,158,11,0.15)] hover:border-amber-500/60'
                    : 'bg-[#120E0D]/80 border-[#D4AF37]/20 hover:border-[#D4AF37]/50'
                }`}
              >
                <div className="flex flex-wrap items-start justify-between gap-2 mb-2">
                  <div className="flex items-center space-x-2.5">
                    <span className={`px-2.5 py-0.5 rounded-full text-[10px] font-black ${
                      isCrit
                        ? 'bg-red-500/20 text-red-300 border border-red-500/40 animate-pulse shadow-[0_0_10px_rgba(239,68,68,0.4)]'
                        : isHigh
                        ? 'bg-amber-500/20 text-amber-300 border border-amber-500/40'
                        : 'bg-[#1A1210] text-[#FDE047] border border-[#D4AF37]/30'
                    }`}>
                      {alert.severity || 'INFO'}
                    </span>
                    <h3 className="text-xs font-bold text-white">{alert.title}</h3>
                  </div>

                  {alert.acknowledged ? (
                    <span className="inline-flex items-center text-[11px] font-semibold text-emerald-400">
                      <CheckCircle className="w-3.5 h-3.5 mr-1 text-emerald-400" />
                      Acknowledged by {alert.acknowledgedBy || 'Operator'}
                    </span>
                  ) : (
                    <span className="text-[11px] font-black text-rose-400">Pending Action</span>
                  )}
                </div>

                <p className="text-xs text-[#A89F9E] mb-3 leading-relaxed">
                  {alert.description}
                </p>

                <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] pt-3 border-t border-[#D4AF37]/15">
                  <div className="flex items-center space-x-3 text-stone-400 font-mono">
                    <span className="flex items-center space-x-1">
                      <Server className="w-3 h-3 text-[#D4AF37]" />
                      <span>{alert.serverName}</span>
                    </span>
                    <span>•</span>
                    <span>{alert.createdAt ? String(alert.createdAt).replace('T', ' ').substring(0, 19) : 'Just now'}</span>
                    {alert.transactionId && (
                      <>
                        <span>•</span>
                        <span className="font-bold text-[#FDE047]">{alert.transactionId}</span>
                      </>
                    )}
                  </div>

                  <div className="flex items-center space-x-2">
                    {/* Escalate to Incident */}
                    <button
                      onClick={() => handleEscalateIncident(alert)}
                      disabled={actionLoading === 'inc_' + alert.id}
                      className="px-3.5 py-1.5 rounded-full bg-rose-500/20 hover:bg-rose-500/30 text-rose-300 font-bold text-xs border border-rose-500/40 transition-all flex items-center space-x-1 cursor-pointer disabled:opacity-50"
                      title="Escalate alert to official ITIL Incident"
                    >
                      <ShieldAlert className="w-3.5 h-3.5 text-rose-400" />
                      <span>{actionLoading === 'inc_' + alert.id ? 'Escalating...' : 'Escalate to Incident'}</span>
                    </button>

                    {/* Dispatch Email Alert */}
                    <button
                      onClick={() => handleDispatchEmail(alert.id)}
                      disabled={actionLoading === 'email_' + alert.id}
                      className="px-3.5 py-1.5 rounded-full bg-[#120E0D] hover:bg-[#1A1210] text-stone-300 font-bold text-xs border border-[#D4AF37]/30 hover:border-[#D4AF37] transition-all flex items-center space-x-1 cursor-pointer disabled:opacity-50"
                    >
                      <Mail className="w-3 h-3 text-[#FDE047]" />
                      <span>{actionLoading === 'email_' + alert.id ? 'Sending...' : 'Dispatch Email'}</span>
                    </button>

                    {/* Acknowledge */}
                    {!alert.acknowledged && (
                      <button
                        onClick={() => handleAcknowledge(alert.id)}
                        disabled={actionLoading === 'ack_' + alert.id}
                        className="px-4 py-1.5 rounded-full btn-gold-gradient text-xs font-black shadow-sm transition-all cursor-pointer disabled:opacity-50"
                      >
                        {actionLoading === 'ack_' + alert.id ? 'Saving...' : 'Acknowledge'}
                      </button>
                    )}
                  </div>
                </div>

              </div>
            );
          })
        )}
      </div>

      {/* Pagination Controls Footer */}
      <div className="p-3.5 mt-5 bg-[#120E0D]/80 border border-[#D4AF37]/20 rounded-2xl flex items-center justify-between text-xs text-[#A89F9E]">
        <div>
          Showing page <span className="font-bold text-white">{currentPage + 1}</span> of{' '}
          <span className="font-bold text-white">{totalPages || 1}</span> ({(Number(totalItems) || 0).toLocaleString()} total alerts)
        </div>

        <div className="flex items-center space-x-2">
          <button
            onClick={() => {
              const prev = Math.max(0, currentPage - 1);
              fetchAlerts(prev, filterSeverity, filterStatus, search);
            }}
            disabled={currentPage === 0 || loading}
            className="px-3.5 py-1.5 rounded-full bg-[#1A1210] border border-[#D4AF37]/30 hover:border-[#D4AF37] text-stone-200 hover:text-white disabled:opacity-30 transition-all font-semibold shadow-xs flex items-center space-x-1 cursor-pointer disabled:cursor-not-allowed"
          >
            <ChevronLeft className="w-3.5 h-3.5" />
            <span>Prev</span>
          </button>

          <span className="px-2 text-xs font-mono font-bold text-[#FDE047]">
            {currentPage + 1} / {totalPages || 1}
          </span>

          <button
            onClick={() => {
              const next = currentPage + 1;
              fetchAlerts(next, filterSeverity, filterStatus, search);
            }}
            disabled={currentPage >= totalPages - 1 || loading}
            className="px-3.5 py-1.5 rounded-full bg-[#1A1210] border border-[#D4AF37]/30 hover:border-[#D4AF37] text-stone-200 hover:text-white disabled:opacity-30 transition-all font-semibold shadow-xs flex items-center space-x-1 cursor-pointer disabled:cursor-not-allowed"
          >
            <span>Next</span>
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>

    </div>
  );
}
