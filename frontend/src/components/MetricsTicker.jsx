import React from 'react';
import { Database, Info, AlertTriangle, AlertOctagon, Flame, Radio, Layers, CheckCircle2, XCircle, Clock, Zap, Activity } from 'lucide-react';

export default function MetricsTicker({ logStats, txStats }) {
  const logItems = [
    {
      label: 'Total Logs',
      value: (Number(logStats?.totalLogs) || 0).toLocaleString(),
      icon: Database,
      iconColor: 'text-[#FDE047]',
      badgeBg: 'bg-[#D4AF37]/15 border border-[#D4AF37]/30',
    },
    {
      label: 'Info Logs',
      value: (Number(logStats?.infoCount) || 0).toLocaleString(),
      icon: Info,
      iconColor: 'text-emerald-400',
      badgeBg: 'bg-emerald-500/15 border border-emerald-500/30',
    },
    {
      label: 'Warnings',
      value: (Number(logStats?.warnCount) || 0).toLocaleString(),
      icon: AlertTriangle,
      iconColor: 'text-amber-300',
      badgeBg: 'bg-amber-500/15 border border-amber-500/30',
    },
    {
      label: 'Errors',
      value: (Number(logStats?.errorCount) || 0).toLocaleString(),
      icon: AlertOctagon,
      iconColor: 'text-rose-400',
      badgeBg: 'bg-rose-500/15 border border-rose-500/30',
    },
    {
      label: 'Critical Alerts',
      value: (Number(logStats?.criticalCount) || 0).toLocaleString(),
      icon: Flame,
      iconColor: 'text-red-400',
      badgeBg: 'bg-red-500/20 border border-red-500/40',
      highlight: (Number(logStats?.criticalCount) || 0) > 0,
    },
    {
      label: 'Online Buffer Status',
      value: (Number(logStats?.onlineCount) || 0).toLocaleString(),
      icon: Radio,
      iconColor: 'text-[#FDE047]',
      badgeBg: 'bg-[#D4AF37]/15 border border-[#D4AF37]/30',
      live: true,
    }
  ];

  const txItems = [
    {
      label: 'Total Transactions',
      value: (Number(txStats?.totalTransactions) || 0).toLocaleString(),
      icon: Layers,
      iconColor: 'text-[#FDE047]',
      badgeBg: 'bg-[#D4AF37]/15 border border-[#D4AF37]/30',
    },
    {
      label: 'Successful Traces',
      value: (Number(txStats?.successCount) || 0).toLocaleString(),
      icon: CheckCircle2,
      iconColor: 'text-emerald-400',
      badgeBg: 'bg-emerald-500/15 border border-emerald-500/30',
    },
    {
      label: 'Failed Traces',
      value: (Number(txStats?.failedCount) || 0).toLocaleString(),
      icon: XCircle,
      iconColor: 'text-rose-400',
      badgeBg: 'bg-rose-500/15 border border-rose-500/30',
      alert: (Number(txStats?.failedCount) || 0) > 0,
    },
    {
      label: 'Average Latency',
      value: `${txStats?.averageLatencyMs ?? 0} ms`,
      icon: Clock,
      iconColor: 'text-amber-300',
      badgeBg: 'bg-amber-500/15 border border-amber-500/30',
    },
    {
      label: 'Active Hops Correlated',
      value: (Number(txStats?.activeHops) || 0).toLocaleString(),
      icon: Zap,
      iconColor: 'text-purple-300',
      badgeBg: 'bg-purple-500/15 border border-purple-500/30',
    }
  ];

  return (
    <div className="space-y-5 mb-6">
      
      {/* 1. Core Banking Logs Telemetry Grid */}
      <div>
        <div className="flex items-center space-x-2 mb-2 px-1">
          <Activity className="w-4 h-4 text-[#D4AF37]" />
          <h3 className="text-xs font-bold text-white uppercase tracking-wider">
            Banking System Logs Telemetry
          </h3>
        </div>

        <div className="grid grid-cols-2 md:grid-cols-3 lg:grid-cols-6 gap-3.5">
          {logItems.map((item, idx) => {
            const Icon = item.icon;
            return (
              <div
                key={idx}
                className="rounded-2xl luxury-glass hover:-translate-y-1 transition-all p-4 flex flex-col justify-between honeycomb-card"
              >
                <div className="flex items-center justify-between mb-2">
                  <span className="text-[11px] font-bold text-[#A89F9E] tracking-wider uppercase">
                    {item.label}
                  </span>
                  <div className={`p-1.5 rounded-xl ${item.badgeBg}`}>
                    <Icon className={`w-4 h-4 ${item.iconColor}`} />
                  </div>
                </div>

                <div className="flex items-baseline justify-between mt-1">
                  {/* Radiant Gold Gradient Number */}
                  <span className="text-2xl sm:text-3xl font-black bg-gradient-to-r from-[#FFF2A3] via-[#F59E0B] to-[#D4AF37] bg-clip-text text-transparent tracking-tight drop-shadow-[0_2px_8px_rgba(212,175,55,0.25)]">
                    {item.value}
                  </span>

                  {item.highlight && (
                    <span className="text-[9px] font-black px-1.5 py-0.5 rounded-full bg-rose-500/20 text-rose-300 border border-rose-500/40 animate-pulse shadow-[0_0_10px_rgba(244,63,94,0.4)]">
                      ALERT
                    </span>
                  )}
                  {item.live && (
                    <span className="inline-flex items-center text-[10px] font-bold text-emerald-400">
                      <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 mr-1 animate-ping"></span>
                      ACTIVE
                    </span>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      </div>

      {/* 2. Multi-Hop Core Transactions & Latency Grid */}
      <div>
        <div className="flex items-center space-x-2 mb-2 px-1">
          <Zap className="w-4 h-4 text-[#D4AF37]" />
          <h3 className="text-xs font-bold text-white uppercase tracking-wider">
            Multi-Hop Core Transactions & Latency Telemetry
          </h3>
        </div>

        <div className="grid grid-cols-2 md:grid-cols-3 lg:grid-cols-5 gap-3.5">
          {txItems.map((item, idx) => {
            const Icon = item.icon;
            return (
              <div
                key={idx}
                className="rounded-2xl luxury-glass hover:-translate-y-1 transition-all p-4 flex flex-col justify-between honeycomb-card"
              >
                <div className="flex items-center justify-between mb-2">
                  <span className="text-[11px] font-bold text-[#A89F9E] tracking-wider uppercase">
                    {item.label}
                  </span>
                  <div className={`p-1.5 rounded-xl ${item.badgeBg}`}>
                    <Icon className={`w-4 h-4 ${item.iconColor}`} />
                  </div>
                </div>

                <div className="flex items-baseline justify-between mt-1">
                  {/* Radiant Gold Gradient Number */}
                  <span className="text-2xl sm:text-3xl font-black bg-gradient-to-r from-[#FFF2A3] via-[#F59E0B] to-[#D4AF37] bg-clip-text text-transparent tracking-tight drop-shadow-[0_2px_8px_rgba(212,175,55,0.25)]">
                    {item.value}
                  </span>

                  {item.alert && (
                    <span className="text-[9px] font-black px-1.5 py-0.5 rounded-full bg-rose-500/20 text-rose-300 border border-rose-500/40">
                      INSPECT
                    </span>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      </div>

    </div>
  );
}
