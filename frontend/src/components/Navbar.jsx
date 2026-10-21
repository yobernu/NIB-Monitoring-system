import React from 'react';
import { Shield, Server, ListFilter, Bot, Bell, Activity, RefreshCw, Users, LogOut, UserCheck, Building } from 'lucide-react';
import nibLogo from '../assets/nib-official-logo.jpg';

export default function Navbar({
  activeTab,
  setActiveTab,
  onOpenChat,
  onSimulateLive,
  alertCount,
  onRefresh,
  currentUser,
  onLogout
}) {
  const userRoles = currentUser?.roles || [];
  const rawRole = userRoles.length > 0 
    ? (typeof userRoles[0] === 'string' ? userRoles[0] : (userRoles[0]?.name || 'OPERATOR'))
    : 'OPERATOR';
  const primaryRole = typeof rawRole === 'string' ? rawRole.replace('ROLE_', '') : 'OPERATOR';

  const navItems = [
    { id: 'dashboard', label: 'Dashboard', icon: Activity },
    { id: 'transactions', label: 'Transactions', icon: Building },
    { id: 'servers', label: 'Servers', icon: Server },
    { id: 'logs', label: 'Logs', icon: ListFilter },
    { id: 'users', label: 'Users', icon: Users },
    { id: 'alerts', label: 'Alerts', icon: Bell, badge: alertCount },
  ];

  return (
    <header className="bg-[#1A1210]/85 backdrop-blur-xl border-b border-[#D4AF37]/25 sticky top-0 z-40 shadow-2xl w-full">
      <div className="w-full max-w-[1400px] mx-auto px-3 sm:px-5 lg:px-6 h-16 flex items-center justify-between gap-2 sm:gap-4">
        
        {/* Brand Header with Clean Containment & Official Brand Mark */}
        <div
          className="flex items-center space-x-3 cursor-pointer group select-none shrink-0 py-1"
          onClick={() => setActiveTab('dashboard')}
        >
          {/* Official Nib Bank Brand Logo */}
          <div className="relative flex items-center justify-center shrink-0">
            <img
              src={nibLogo}
              alt="Nib International Bank Official Logo"
              className="h-10 w-auto max-w-[90px] object-contain rounded-lg bg-white p-1 border border-[#D4AF37]/50 shadow-md group-hover:border-[#FDE047] transition-all group-hover:shadow-[0_0_12px_rgba(212,175,55,0.35)]"
            />
          </div>

          {/* Header Typography with Structured Layout & Containment */}
          <div className="flex flex-col justify-center min-w-0">
            <div className="flex items-center space-x-2 leading-none">
              <span className="font-black text-base sm:text-lg text-white tracking-wide group-hover:text-[#FDE047] transition-colors whitespace-nowrap">
                NIB BANK
              </span>
              <span className="text-[10px] px-2 py-0.5 rounded-full bg-[#D4AF37]/15 text-[#FDE047] border border-[#D4AF37]/40 font-bold uppercase tracking-wider whitespace-nowrap shadow-[0_0_10px_rgba(212,175,55,0.2)]">
                NOC MONITOR
              </span>
            </div>
            <p className="text-[10px] sm:text-[11px] text-[#A89F9E] font-medium tracking-normal mt-1 leading-tight whitespace-nowrap">
              Core Banking & Payment Operations Monitor
            </p>
          </div>
        </div>

        {/* Navigation Tabs */}
        <nav className="hidden md:flex items-center space-x-1 lg:space-x-1.5 shrink-0">
          {navItems.map((item) => {
            const Icon = item.icon;
            const isActive = activeTab === item.id;
            return (
              <button
                key={item.id}
                onClick={() => setActiveTab(item.id)}
                className={`px-2.5 lg:px-3.5 py-1.5 rounded-full text-xs font-bold transition-all flex items-center space-x-1.5 relative ${
                  isActive
                    ? 'bg-gradient-to-r from-amber-400 via-yellow-500 to-amber-600 text-[#0D0A09] font-black shadow-[0_0_15px_rgba(212,175,55,0.4)]'
                    : 'text-[#A89F9E] hover:text-white hover:bg-white/5'
                }`}
              >
                <Icon className={`w-3.5 h-3.5 ${isActive ? 'text-[#0D0A09]' : 'text-[#D4AF37]'}`} />
                <span>{item.label}</span>
                {item.badge > 0 && (
                  <span className="px-1.5 py-0.2 rounded-full text-[9px] font-black bg-rose-500 text-white animate-pulse shadow-[0_0_8px_rgba(244,63,94,0.6)]">
                    {item.badge}
                  </span>
                )}
              </button>
            );
          })}
        </nav>

        {/* Right Actions, Active User Profile & Sleek Logout Button */}
        <div className="flex items-center space-x-1.5 sm:space-x-2 shrink-0">
          
          {/* Refresh Action */}
          <button
            onClick={onRefresh}
            title="Refresh telemetry"
            className="p-1.5 sm:p-2 text-[#A89F9E] hover:text-[#FDE047] hover:bg-white/5 rounded-full transition-colors cursor-pointer"
          >
            <RefreshCw className="w-4 h-4" />
          </button>

          {/* Simulate Live Event (Neon Glass Emerald) */}
          <button
            onClick={onSimulateLive}
            title="Simulate live transaction stream"
            className="hidden xl:flex items-center space-x-1.5 px-3 py-1.5 text-xs font-bold rounded-full bg-emerald-500/20 hover:bg-emerald-500/30 text-emerald-300 border border-emerald-500/40 shadow-[0_0_12px_rgba(16,185,129,0.25)] transition-all transform hover:scale-105 cursor-pointer"
          >
            <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 animate-ping"></span>
            <span>Simulate Live</span>
          </button>

          {/* AI Chatbot Assistant (Radiant Gold Gradient) */}
          <button
            onClick={onOpenChat}
            className="flex items-center space-x-1.5 px-2.5 sm:px-3.5 py-1.5 text-xs font-black rounded-full bg-gradient-to-r from-amber-400 via-yellow-500 to-amber-600 text-[#0D0A09] shadow-[0_0_18px_rgba(212,175,55,0.4)] hover:shadow-[0_0_24px_rgba(212,175,55,0.6)] transition-all transform hover:scale-105 cursor-pointer"
          >
            <Bot className="w-4 h-4 text-[#0D0A09]" />
            <span>Chatbot</span>
          </button>

          {/* Authenticated Staff Profile Pill */}
          {currentUser && (
            <div className="hidden lg:flex items-center space-x-2 px-2.5 py-1 rounded-full bg-[#120E0D]/80 border border-[#D4AF37]/30 text-xs shadow-inner">
              <div className="w-6 h-6 rounded-full bg-gradient-to-br from-amber-400 to-yellow-600 flex items-center justify-center text-[#0D0A09] font-black text-[10px] shadow-sm">
                {(currentUser.fullName || currentUser.username || 'U')[0].toUpperCase()}
              </div>
              <div className="flex flex-col text-left leading-tight">
                <span className="font-bold text-white text-[11px] truncate max-w-[80px]">
                  {currentUser.fullName || currentUser.username}
                </span>
                <span className="text-[9px] text-[#FDE047] font-semibold">
                  {primaryRole}
                </span>
              </div>
            </div>
          )}

          {/* Sleek Pill-shaped Logout Button */}
          <button
            onClick={onLogout}
            title="Logout and switch account"
            className="flex items-center space-x-1.5 px-3 py-1.5 text-xs font-bold rounded-full bg-rose-500/20 hover:bg-rose-500/30 text-rose-300 border border-rose-500/40 shadow-[0_0_12px_rgba(244,63,94,0.2)] transition-all transform hover:scale-105 cursor-pointer shrink-0"
          >
            <LogOut className="w-3.5 h-3.5" />
            <span>Logout</span>
          </button>

        </div>

      </div>

      {/* Mobile Nav Drawer Row */}
      <div className="md:hidden flex items-center justify-around py-2 px-2 bg-[#120E0D] border-t border-[#D4AF37]/20 text-xs text-[#A89F9E]">
        {navItems.map((item) => (
          <button
            key={item.id}
            onClick={() => setActiveTab(item.id)}
            className={`px-2 py-1 rounded-md transition-colors ${
              activeTab === item.id ? 'text-[#FDE047] font-bold' : 'text-[#A89F9E] hover:text-white'
            }`}
          >
            {item.label}
          </button>
        ))}
      </div>

    </header>
  );
}
