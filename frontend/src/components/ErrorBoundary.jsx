import React from 'react';
import { AlertOctagon, RefreshCw, LogIn } from 'lucide-react';

export default class ErrorBoundary extends React.Component {
  constructor(props) {
    super(props);
    this.state = { hasError: false, error: null };
  }

  static getDerivedStateFromError(error) {
    return { hasError: true, error };
  }

  componentDidCatch(error, errorInfo) {
    console.error('Unhandled React Error in Component Tree:', error, errorInfo);
  }

  handleReset = () => {
    localStorage.removeItem('nib_token');
    localStorage.removeItem('nib_user');
    window.location.reload();
  };

  render() {
    if (this.state.hasError) {
      return (
        <div className="min-h-screen golden-honeycomb-bg text-stone-100 flex items-center justify-center p-6 font-sans">
          <div className="max-w-lg w-full luxury-glass border border-[#D4AF37]/35 rounded-3xl p-8 shadow-2xl text-center honeycomb-card">
            
            <div className="w-16 h-16 rounded-2xl bg-rose-500/15 border border-rose-500/30 flex items-center justify-center mx-auto mb-4 text-rose-400 shadow-[0_0_15px_rgba(244,63,94,0.3)]">
              <AlertOctagon className="w-8 h-8" />
            </div>

            <h1 className="text-xl font-black text-white mb-2">
              Nib Bank Operations Console
            </h1>
            <p className="text-xs text-[#A89F9E] mb-6 leading-relaxed">
              The telemetry interface encountered an unexpected client runtime exception. Your session data and operational logs remain completely safe in the backend.
            </p>

            {this.state.error && (
              <div className="bg-[#0D0A09] border border-rose-500/30 p-3.5 rounded-xl text-left font-mono text-[11px] text-rose-300 mb-6 overflow-x-auto max-h-36">
                {this.state.error.message || String(this.state.error)}
              </div>
            )}

            <div className="flex flex-col sm:flex-row items-center justify-center gap-3">
              <button
                onClick={() => window.location.reload()}
                className="w-full sm:w-auto px-5 py-2.5 rounded-full btn-gold-gradient text-xs font-black flex items-center justify-center space-x-1.5 transition-all shadow-md cursor-pointer"
              >
                <RefreshCw className="w-4 h-4 text-[#0D0A09]" />
                <span>Reload Interface</span>
              </button>

              <button
                onClick={this.handleReset}
                className="w-full sm:w-auto px-5 py-2.5 rounded-full bg-[#120E0D] hover:bg-[#1A1210] text-stone-200 font-bold text-xs flex items-center justify-center space-x-1.5 border border-[#D4AF37]/30 transition-all cursor-pointer"
              >
                <LogIn className="w-4 h-4 text-[#FDE047]" />
                <span>Reset & Re-login</span>
              </button>
            </div>

          </div>
        </div>
      );
    }

    return this.props.children;
  }
}
