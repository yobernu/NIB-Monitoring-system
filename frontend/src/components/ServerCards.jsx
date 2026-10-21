import React, { useState, useRef } from 'react';
import { Server, Activity, CheckCircle2, AlertTriangle, XCircle, ArrowUpRight, UploadCloud, FileText, Check } from 'lucide-react';
import { logsApi } from '../api/client';

export default function ServerCards({ servers = [], onSelectServer, onUpdateStatus, onLogUploaded }) {
  const [uploadingServer, setUploadingServer] = useState(null);
  const [uploadSuccess, setUploadSuccess] = useState(null);
  const fileInputRef = useRef(null);

  const safeServers = Array.isArray(servers) ? servers : [];

  const getStatusBadge = (status) => {
    switch (status?.toUpperCase()) {
      case 'ONLINE':
        return (
          <span className="inline-flex items-center px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30 shadow-[0_0_8px_rgba(16,185,129,0.25)]">
            <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 mr-1.5 animate-pulse"></span>
            ONLINE
          </span>
        );
      case 'DEGRADED':
        return (
          <span className="inline-flex items-center px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30 shadow-[0_0_8px_rgba(245,158,11,0.2)]">
            <span className="w-1.5 h-1.5 rounded-full bg-amber-400 mr-1.5"></span>
            DEGRADED
          </span>
        );
      default:
        return (
          <span className="inline-flex items-center px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-rose-500/15 text-rose-300 border border-rose-500/30 shadow-[0_0_8px_rgba(244,63,94,0.2)]">
            <span className="w-1.5 h-1.5 rounded-full bg-rose-500 mr-1.5"></span>
            OFFLINE
          </span>
        );
    }
  };

  const handleUploadClick = (serverName) => {
    setUploadingServer(serverName);
    if (fileInputRef.current) {
      fileInputRef.current.value = '';
      fileInputRef.current.click();
    }
  };

  const handleFileChange = async (e) => {
    const file = e.target.files?.[0];
    if (!file || !uploadingServer) return;

    try {
      const res = await logsApi.uploadLogFile(file, uploadingServer);
      setUploadSuccess({
        server: uploadingServer,
        message: res.data.message || `Uploaded ${file.name} successfully`,
        count: res.data.logCount || 0
      });

      if (onLogUploaded) {
        onLogUploaded();
      }

      setTimeout(() => setUploadSuccess(null), 5000);
    } catch (err) {
      alert('Upload failed: ' + (err.response?.data?.error || err.message));
    } finally {
      setUploadingServer(null);
    }
  };

  return (
    <div>
      {/* Hidden file input for uploads */}
      <input
        type="file"
        ref={fileInputRef}
        onChange={handleFileChange}
        accept=".log,.txt"
        className="hidden"
      />

      {/* Upload Notification Banner */}
      {uploadSuccess && (
        <div className="mb-4 p-3.5 rounded-2xl bg-emerald-500/15 border border-emerald-500/30 flex items-center justify-between text-xs text-emerald-300 shadow-[0_0_15px_rgba(16,185,129,0.2)] animate-fadeIn">
          <div className="flex items-center space-x-2">
            <Check className="w-4 h-4 text-emerald-400" />
            <span>
              <strong>{uploadSuccess.server}:</strong> {uploadSuccess.message} ({uploadSuccess.count} entries parsed & saved)
            </span>
          </div>
          <button
            onClick={() => setUploadSuccess(null)}
            className="text-emerald-300 hover:text-white font-bold ml-2 text-sm"
          >
            ✕
          </button>
        </div>
      )}

      {/* Grid of Frosted Luxury Glass Server Cards */}
      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-4 mb-6">
        {safeServers.map((server, idx) => {
          const sName = server.name || server.serverName || `server-${idx + 1}`;
          const totalCount = Number(server.totalLogCount) || 0;
          const errorCount = Number(server.errorLogCount) || 0;
          const errorPercent = totalCount > 0
            ? ((errorCount / totalCount) * 100).toFixed(1)
            : '0.0';

          return (
            <div
              key={sName}
              className="rounded-2xl luxury-glass hover:-translate-y-1 transition-all p-5 flex flex-col justify-between honeycomb-card group"
            >
              <div>
                {/* Header */}
                <div className="flex items-start justify-between mb-3">
                  <div className="flex items-center space-x-2.5">
                    <div className="p-2.5 rounded-xl bg-[#D4AF37]/15 border border-[#D4AF37]/30 text-[#FDE047] group-hover:border-[#FDE047] transition-all shadow-sm">
                      <Server className="w-5 h-5" />
                    </div>
                    <div>
                      <h3 className="font-bold text-sm text-white group-hover:text-[#FDE047] transition-colors">
                        {sName}
                      </h3>
                      <p className="text-[11px] text-[#A89F9E] font-mono">{server.ipAddress || '192.168.10.x'}</p>
                    </div>
                  </div>
                  {getStatusBadge(server.status)}
                </div>

                {/* Title & Desc */}
                <div className="mb-3">
                  <h4 className="text-xs font-bold text-stone-200">{server.displayName || sName}</h4>
                  <p className="text-[11px] text-[#A89F9E] line-clamp-2 mt-0.5 leading-relaxed">
                    {server.description || 'Core Banking Application & Processing Node'}
                  </p>
                </div>

                {/* Protocol Badges */}
                <div className="flex flex-wrap gap-1.5 mb-3.5">
                  <span className="text-[10px] font-semibold px-2 py-0.5 rounded-full bg-[#120E0D] text-stone-300 border border-[#D4AF37]/20">
                    {server.serverType || 'STANDALONE'}
                  </span>
                  <span className="text-[10px] font-mono font-bold px-2 py-0.5 rounded-full bg-[#D4AF37]/15 text-[#FDE047] border border-[#D4AF37]/30">
                    {server.logFormat || 'NLOG'}
                  </span>
                </div>

                {/* Metrics Box */}
                <div className="grid grid-cols-2 gap-2 p-2.5 rounded-xl bg-[#120E0D]/80 border border-[#D4AF37]/20 mb-3.5 text-center">
                  <div>
                    <div className="text-[10px] uppercase font-bold text-[#A89F9E]">Total Logs</div>
                    <div className="text-base font-extrabold text-[#FDE047]">
                      {totalCount.toLocaleString()}
                    </div>
                  </div>
                  <div>
                    <div className="text-[10px] uppercase font-bold text-[#A89F9E]">Error Rate</div>
                    <div className={`text-base font-extrabold ${errorCount > 0 ? 'text-rose-400' : 'text-emerald-400'}`}>
                      {errorPercent}%
                    </div>
                  </div>
                </div>

                {/* Radiant Gold Upload Button for this server */}
                <div className="mb-3">
                  <button
                    onClick={() => handleUploadClick(sName)}
                    className="w-full py-2 px-3 rounded-full btn-gold-gradient text-xs font-black flex items-center justify-center space-x-1.5 shadow-md cursor-pointer"
                    title={`Upload log file directly to ${sName}`}
                  >
                    <UploadCloud className="w-3.5 h-3.5 text-[#0D0A09]" />
                    <span>Upload Log File</span>
                  </button>
                </div>
              </div>

              {/* Card Footer Controls */}
              <div className="pt-3 border-t border-[#D4AF37]/20 flex items-center justify-between">
                {/* Form Selector */}
                <select
                  value={server.status || 'ONLINE'}
                  onChange={(e) => onUpdateStatus(sName, e.target.value)}
                  className="bg-[#120E0D] border border-[#D4AF37]/30 text-[11px] font-medium text-stone-200 rounded-xl px-2.5 py-1 outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all cursor-pointer"
                >
                  <option value="ONLINE">Online</option>
                  <option value="DEGRADED">Degraded</option>
                  <option value="OFFLINE">Offline</option>
                </select>

                <button
                  onClick={() => onSelectServer(sName)}
                  className="text-xs font-bold text-[#FDE047] hover:text-white flex items-center space-x-1 transition-colors group-hover:translate-x-0.5 cursor-pointer"
                >
                  <span>Inspect Logs</span>
                  <ArrowUpRight className="w-3.5 h-3.5" />
                </button>
              </div>

            </div>
          );
        })}
      </div>
    </div>
  );
}
