import React, { useState } from 'react';
import { Lock, User, Key, Eye, EyeOff, ShieldCheck, ArrowRight, Shield } from 'lucide-react';
import BeeLogo from './BeeLogo';
import { authApi } from '../api/client';

export default function LoginPage({ onLoginSuccess }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  const handleLogin = async (e) => {
    e.preventDefault();
    if (!username.trim() || !password) {
      setError('Please provide both username and password.');
      return;
    }

    setError(null);
    setLoading(true);
    try {
      const res = await authApi.login(username.trim(), password);
      const data = res.data;
      if (data.token) {
        localStorage.setItem('nib_token', data.token);
      }
      localStorage.setItem('nib_user', JSON.stringify(data));
      if (onLoginSuccess) {
        onLoginSuccess(data);
      }
    } catch (err) {
      const msg = err.response?.data?.message || err.response?.data?.error || 'Invalid credentials or user disabled.';
      setError(msg);
    } finally {
      setLoading(false);
    }
  };

  const handleQuickFill = (u, p) => {
    setUsername(u);
    setPassword(p);
  };

  return (
    <div className="min-h-screen golden-honeycomb-bg flex flex-col justify-between relative overflow-hidden font-sans text-stone-100">
      
      {/* Ambient Glowing Golden Honeycomb Nodes in the Background */}
      <div className="absolute top-12 left-10 pointer-events-none opacity-20 md:opacity-35 z-0">
        <BeeLogo className="w-20 h-20 md:w-28 md:h-28" animated={true} />
      </div>

      <div className="absolute bottom-16 right-12 pointer-events-none opacity-15 md:opacity-25 z-0">
        <BeeLogo className="w-16 h-16 md:w-20 md:h-20" animated={false} />
      </div>

      {/* Top Header Bar */}
      <header className="bg-[#1A1210]/85 backdrop-blur-xl border-b border-[#D4AF37]/25 py-3.5 px-6 shadow-2xl relative z-10">
        <div className="max-w-7xl mx-auto flex items-center justify-between">
          <div className="flex items-center space-x-3">
            <div className="w-9 h-9 rounded-xl bg-gradient-to-br from-[#78350F] via-[#451A03] to-[#1C0D02] border-2 border-[#D4AF37]/60 flex items-center justify-center shadow-lg">
              <span className="font-black text-[#FDE047] text-xs tracking-tight">NIB</span>
            </div>
            <div>
              <span className="font-black text-sm text-white tracking-wider">NIB BANK (S.C.)</span>
              <span className="text-[10px] ml-2 px-2 py-0.5 rounded-full bg-[#D4AF37]/15 text-[#FDE047] border border-[#D4AF37]/40 font-bold uppercase tracking-wider">
                SECURITY PORTAL
              </span>
            </div>
          </div>
          <div className="flex items-center space-x-2 text-xs text-[#A89F9E]">
            <ShieldCheck className="w-4 h-4 text-[#D4AF37]" />
            <span className="hidden sm:inline">256-Bit TLS Encrypted Session</span>
          </div>
        </div>
      </header>

      {/* Main Login Card Area */}
      <main className="flex-1 flex items-center justify-center p-4 sm:p-6 relative z-10">
        <div className="w-full max-w-md">

          {/* Frosted Luxury Glass Card */}
          <div className="rounded-3xl luxury-glass p-7 sm:p-10 relative overflow-hidden honeycomb-card">
            
            {/* Top Honeycomb Radiant Gold Accent Line */}
            <div className="absolute top-0 left-0 right-0 h-1 bg-gradient-to-r from-transparent via-[#FDE047] to-transparent shadow-[0_0_12px_rgba(212,175,55,0.8)]" />

            {/* Brand Header */}
            <div className="text-center mb-7">
              <div className="inline-flex items-center justify-center mb-3">
                <div className="relative">
                  <BeeLogo className="w-14 h-14" animated={true} />
                </div>
              </div>

              {/* Pure White Heading */}
              <h1 className="text-2xl sm:text-3xl font-black text-white tracking-tight">
                Nib Bank Monitor
              </h1>
              <p className="text-xs text-[#A89F9E] mt-1.5 font-medium">
                Enterprise NOC & Core Banking Telemetry Console
              </p>
            </div>

            {/* Error Banner */}
            {error && (
              <div className="mb-5 p-3 rounded-xl bg-rose-500/15 border border-rose-500/30 text-rose-300 text-xs font-medium flex items-start space-x-2 animate-fadeIn shadow-[0_0_15px_rgba(244,63,94,0.2)]">
                <span className="font-bold text-rose-400">Error:</span>
                <span>{error}</span>
              </div>
            )}

            {/* Credentials Form */}
            <form onSubmit={handleLogin} className="space-y-4">
              <div>
                <label className="block text-xs font-bold text-stone-300 uppercase tracking-wider mb-1.5">
                  Staff Username
                </label>
                <div className="relative">
                  <User className="w-4 h-4 absolute left-3.5 top-1/2 -translate-y-1/2 text-[#A89F9E]" />
                  <input
                    type="text"
                    required
                    value={username}
                    onChange={(e) => setUsername(e.target.value)}
                    placeholder="Enter staff username"
                    autoComplete="username"
                    className="w-full bg-[#120E0D]/90 border border-[#D4AF37]/30 rounded-xl pl-10 pr-3.5 py-2.5 text-xs text-white font-medium placeholder-[#A89F9E]/50 focus:outline-none focus:border-[#FDE047] focus:ring-2 focus:ring-[#D4AF37]/25 transition-all"
                  />
                </div>
              </div>

              <div>
                <label className="block text-xs font-bold text-stone-300 uppercase tracking-wider mb-1.5">
                  Secure Password
                </label>
                <div className="relative">
                  <Lock className="w-4 h-4 absolute left-3.5 top-1/2 -translate-y-1/2 text-[#A89F9E]" />
                  <input
                    type={showPassword ? 'text' : 'password'}
                    required
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="Enter password"
                    autoComplete="current-password"
                    className="w-full bg-[#120E0D]/90 border border-[#D4AF37]/30 rounded-xl pl-10 pr-10 py-2.5 text-xs text-white font-medium placeholder-[#A89F9E]/50 focus:outline-none focus:border-[#FDE047] focus:ring-2 focus:ring-[#D4AF37]/25 transition-all"
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword(!showPassword)}
                    className="absolute right-3.5 top-1/2 -translate-y-1/2 text-[#A89F9E] hover:text-white focus:outline-none"
                  >
                    {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                  </button>
                </div>
              </div>

              {/* Radiant Metallic Gold Button */}
              <button
                type="submit"
                disabled={loading}
                className="w-full mt-3 py-3 px-6 rounded-full btn-gold-gradient text-xs uppercase tracking-wider shadow-lg flex items-center justify-center space-x-2 disabled:opacity-50 cursor-pointer"
              >
                {loading ? (
                  <div className="flex items-center space-x-2">
                    <div className="w-4 h-4 border-2 border-[#0D0A09] border-t-transparent rounded-full animate-spin"></div>
                    <span>Authenticating...</span>
                  </div>
                ) : (
                  <>
                    <span>Sign In to Telemetry Console</span>
                    <ArrowRight className="w-4 h-4" />
                  </>
                )}
              </button>
            </form>

            {/* Quick Demo Access Pills */}
            <div className="mt-6 pt-4 border-t border-[#D4AF37]/20">
              <span className="text-[10px] font-bold uppercase tracking-wider text-[#A89F9E] block mb-2 text-center">
                Demo Quick Access
              </span>
              <div className="grid grid-cols-2 gap-2 text-[11px]">
                <button
                  type="button"
                  onClick={() => handleQuickFill('tiruwork', 'NibAdmin2026!')}
                  className="px-2 py-1.5 rounded-lg bg-[#120E0D]/70 border border-[#D4AF37]/20 hover:border-[#D4AF37]/60 text-left transition-all text-[#FDE047]"
                >
                  <span className="font-bold block text-white">tiruwork</span>
                  <span className="text-[10px] text-[#A89F9E]">Admin</span>
                </button>
                <button
                  type="button"
                  onClick={() => handleQuickFill('emeliya', 'NibOperator2026!')}
                  className="px-2 py-1.5 rounded-lg bg-[#120E0D]/70 border border-[#D4AF37]/20 hover:border-[#D4AF37]/60 text-left transition-all text-[#FDE047]"
                >
                  <span className="font-bold block text-white">emeliya</span>
                  <span className="text-[10px] text-[#A89F9E]">Operator</span>
                </button>
              </div>
            </div>

            {/* Bottom Security Note */}
            <div className="mt-6 pt-4 border-t border-[#D4AF37]/15 text-center">
              <div className="inline-flex items-center space-x-1.5 text-[11px] text-[#A89F9E]">
                <Shield className="w-3.5 h-3.5 text-emerald-400" />
                <span>Protected by Nib Bank Dynamic RBAC & 256-Bit TLS</span>
              </div>
              <p className="text-[10px] text-[#A89F9E]/70 mt-1">
                Authorized Personnel Only • All Ingress Sessions Audited
              </p>
            </div>

          </div>

        </div>
      </main>

      {/* Footer */}
      <footer className="bg-[#1A1210]/90 backdrop-blur-xl border-t border-[#D4AF37]/25 py-3.5 text-center text-xs text-[#A89F9E] relative z-10 shadow-2xl">
        <div className="max-w-7xl mx-auto px-4 flex flex-col sm:flex-row items-center justify-between gap-2">
          <div className="flex items-center space-x-2">
            <span className="font-black text-[#FDE047]">NIB BANK (S.C.)</span>
            <span className="text-[#A89F9E]">• Information Technology & Cyber Security</span>
          </div>
          <span className="text-[11px] text-[#A89F9E]/80">
            Strict Corporate Security Compliance Enforced
          </span>
        </div>
      </footer>

    </div>
  );
}
