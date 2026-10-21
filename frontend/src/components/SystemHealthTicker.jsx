import React, { useRef } from 'react';
import { Server, Activity, ArrowRight, ShieldCheck, UploadCloud, CheckCircle2, AlertTriangle, XCircle, HeartPulse } from 'lucide-react';
import { logsApi } from '../api/client';

export default function SystemHealthTicker({ servers = [], onNavigateServers, onLogUploaded }) {
  const fileInputRef = useRef(null);

  const safeServers = Array.isArray(servers) ? servers : [];
  const totalServers = safeServers.length || 4;
  const onlineCount = safeServers.filter(s => s?.status?.toUpperCase() === 'ONLINE').length;
  const degradedCount = safeServers.filter(s => s?.status?.toUpperCase() === 'DEGRADED').length;
  const offlineCount = safeServers.filter(s => s?.status?.toUpperCase() === 'OFFLINE').length;

  const uptimePercent = totalServers > 0
    ? (((onlineCount + (degradedCount * 0.5)) / totalServers) * 100).toFixed(1)
    : '100.0';

  const handleQuickUpload = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;

    try {
      const res = await logsApi.uploadLogFile(file, 'nib-superapp-srv01');
      alert(`Success: ${res.data.message || 'File uploaded successfully'}`);
      if (onLogUploaded) onLogUploaded();
    } catch (err) {
      alert('Upload failed: ' + (err.response?.data?.error || err.message));
    }
  };

  return (
    <div className="rounded-2xl luxury-glass p-5 sm:p-6 honeycomb-card mb-6">
      <input
        type="file"
        ref={fileInputRef}
        onChange={handleQuickUpload}
        accept=".log,.txt"
        className="hidden"
      />

      <div className="flex flex-wrap items-center justify-between gap-4 pb-4 mb-4 border-b border-[#D4AF37]/20">
        
        {/* Left: Overall Health Badge */}
        <div className="flex items-center space-x-3">
          <div className="p-2.5 rounded-2xl bg-emerald-500/15 text-emerald-400 border border-emerald-500/30 shadow-[0_0_15px_rgba(16,185,129,0.25)]">
            <HeartPulse className="w-5 h-5 text-emerald-400 animate-pulse" />
          </div>
          <div>
            <div className="flex items-center space-x-2">
              <h3 className="text-sm font-bold text-white">
                Core Infrastructure Status
              </h3>
              <span className="inline-flex items-center px-2.5 py-0.5 rounded-full text-[10px] font-black bg-emerald-500/20 text-emerald-300 border border-emerald-500/40 shadow-[0_0_10px_rgba(16,185,129,0.3)]">
                <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 mr-1 animate-ping"></span>
                {uptimePercent}% UPTIME
              </span>
            </div>
            <p className="text-xs text-[#A89F9E] mt-0.5">
              Live heartbeat telemetry across all {totalServers} core banking nodes ({onlineCount} Active, {degradedCount} Degraded, {offlineCount} Offline)
            </p>
          </div>
        </div>

        {/* Right: Quick Actions */}
        <div className="flex items-center space-x-2.5">
          <button
            onClick={() => fileInputRef.current?.click()}
            className="flex items-center space-x-1.5 px-3.5 py-1.5 rounded-full bg-[#120E0D]/80 hover:bg-[#120E0D] text-stone-200 hover:text-white font-bold text-xs border border-[#D4AF37]/30 hover:border-[#D4AF37]/60 transition-all cursor-pointer shadow-sm"
            title="Upload a log file directly"
          >
            <UploadCloud className="w-3.5 h-3.5 text-[#FDE047]" />
            <span>Upload Log</span>
          </button>

          <button
            onClick={onNavigateServers}
            className="flex items-center space-x-1.5 px-4 py-1.5 rounded-full btn-gold-gradient text-xs font-black shadow-md cursor-pointer group"
          >
            <span>Dedicated Server Hub</span>
            <ArrowRight className="w-3.5 h-3.5 group-hover:translate-x-0.5 transition-transform" />
          </button>
        </div>

      </div>

      {/* Compact Node Status Chips Row */}
      <div className="grid grid-cols-2 md:grid-cols-4 gap-3">
        {safeServers.map((server, idx) => {
          const isOnline = server?.status?.toUpperCase() === 'ONLINE';
          const isDegraded = server?.status?.toUpperCase() === 'DEGRADED';

          let statusBadge = (
            <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[10px] font-bold bg-rose-500/15 text-rose-300 border border-rose-500/30">
              <span className="w-1.5 h-1.5 rounded-full bg-rose-500 mr-1.5"></span>
              OFFLINE
            </span>
          );

          if (isOnline) {
            statusBadge = (
              <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30 shadow-[0_0_8px_rgba(16,185,129,0.25)]">
                <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 mr-1.5 animate-pulse"></span>
                ONLINE
              </span>
            );
          } else if (isDegraded) {
            statusBadge = (
              <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[10px] font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">
                <span className="w-1.5 h-1.5 rounded-full bg-amber-400 mr-1.5"></span>
                DEGRADED
              </span>
            );
          }

          return (
            <div
              key={server?.id || server?.serverName || idx}
              className="p-3 rounded-xl bg-[#120E0D]/60 border border-[#D4AF37]/20 hover:border-[#D4AF37]/50 transition-all flex flex-col justify-between"
            >
              <div className="flex items-center justify-between mb-1.5">
                <span className="font-mono text-xs font-bold text-white truncate">
                  {server?.serverName || `node-0${idx + 1}`}
                </span>
                {statusBadge}
              </div>
              <div className="flex items-center justify-between text-[11px] text-[#A89F9E]">
                <span>{server?.protocolFormat || 'TCP/IP'}</span>
                <span className="font-mono text-[10px] text-stone-400">{server?.ipAddress || '192.168.10.x'}</span>
              </div>
            </div>
          );
        })}
      </div>

    </div>
  );
}
