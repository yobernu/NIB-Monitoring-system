import React from 'react';
import { AlertOctagon, LogOut, RefreshCw } from 'lucide-react';
import { clearSession } from '../auth/session';
import { Button, Card } from './ui';

/**
 * Last-resort UI for unexpected render errors. Reloading keeps the session; signing out
 * is an explicit choice (clears the stored session) — never automatic.
 */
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

  handleReload = () => {
    window.location.reload();
  };

  handleSignOut = () => {
    clearSession();
    window.location.reload();
  };

  render() {
    if (!this.state.hasError) {
      return this.props.children;
    }

    const message = this.state.error?.message || String(this.state.error || 'Unknown error');
    return (
      <div className="min-h-screen bg-canvas text-fg flex items-center justify-center p-4 sm:p-6">
        <Card role="alert" className="w-full max-w-lg text-center p-8">
          <span className="mx-auto mb-4 inline-flex h-14 w-14 items-center justify-center rounded-2xl bg-danger-soft text-danger">
            <AlertOctagon className="w-7 h-7" aria-hidden="true" />
          </span>
          <h1 className="text-xl font-semibold text-fg">Something went wrong</h1>
          <p className="mt-2 text-sm text-muted">
            The monitoring console hit an unexpected error in your browser. Your session and all operational data on the
            server are safe. Reload the page to continue.
          </p>

          <details className="mt-5 text-left">
            <summary className="cursor-pointer text-sm font-medium text-muted hover:text-fg">Technical details</summary>
            <pre className="mt-2 max-h-36 overflow-auto scroll-thin rounded-xl border border-line bg-surface-2 p-3 font-mono text-xs text-danger whitespace-pre-wrap break-words">
              {message}
            </pre>
          </details>

          <div className="mt-6 flex flex-col-reverse sm:flex-row items-stretch sm:items-center justify-center gap-2">
            <Button variant="secondary" icon={LogOut} onClick={this.handleSignOut}>
              Sign out
            </Button>
            <Button icon={RefreshCw} onClick={this.handleReload}>
              Reload
            </Button>
          </div>
        </Card>
      </div>
    );
  }
}
