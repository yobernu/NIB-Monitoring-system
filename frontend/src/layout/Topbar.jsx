import React, { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Bell, Menu, RefreshCw, Radio, Search } from 'lucide-react';
import { Button, IconButton, SearchInput } from '../components/ui';

/**
 * Slim top bar: page title, global search (transaction id or text -> Logs), refresh,
 * Simulate live (when permitted & enabled) and the alerts bell.
 */
export default function Topbar({ title, onOpenMenu, menuButtonRef, onRefresh, showSimulate, onSimulate, alertCount = 0, showAlerts }) {
  const navigate = useNavigate();
  const [query, setQuery] = useState('');
  const [simulating, setSimulating] = useState(false);

  const submitSearch = (e) => {
    e.preventDefault();
    const q = query.trim();
    if (!q) return;
    navigate(`/logs?search=${encodeURIComponent(q)}`);
    setQuery('');
  };

  const simulate = async () => {
    setSimulating(true);
    try {
      await onSimulate?.();
    } finally {
      setSimulating(false);
    }
  };

  return (
    <header className="sticky top-0 z-30 h-16 shrink-0 border-b border-line bg-surface/85 backdrop-blur supports-[backdrop-filter]:bg-surface/70">
      <div className="flex h-full items-center gap-3 px-4 sm:px-6">
        <IconButton ref={menuButtonRef} icon={Menu} label="Open navigation" onClick={onOpenMenu} className="lg:hidden -ml-1" />
        <h1 className="text-lg font-semibold text-fg truncate min-w-0">{title}</h1>

        <form role="search" onSubmit={submitSearch} className="ml-auto hidden md:block w-full max-w-xs lg:max-w-sm">
          <label htmlFor="global-search" className="sr-only">Search logs or transaction ID</label>
          <SearchInput
            id="global-search"
            size="sm"
            placeholder="Search transaction ID or logs…"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            maxLength={200}
          />
        </form>

        <div className="flex items-center gap-1.5 ml-auto md:ml-0">
          {/* Below md the search field is hidden: keep search one tap away */}
          <Link
            to="/logs"
            aria-label="Search logs"
            title="Search logs"
            className="md:hidden inline-flex h-10 w-10 items-center justify-center rounded-xl text-muted hover:text-fg hover:bg-surface-2"
          >
            <Search className="w-[18px] h-[18px]" aria-hidden="true" />
          </Link>
          <IconButton icon={RefreshCw} label="Refresh data" onClick={onRefresh} />
          {showAlerts && (
            <Link
              to="/alerts"
              aria-label={`Alerts${alertCount ? `, ${alertCount} unacknowledged` : ''}`}
              title="Alerts"
              className="relative inline-flex h-10 w-10 items-center justify-center rounded-xl text-muted hover:text-fg hover:bg-surface-2"
            >
              <Bell className="w-[18px] h-[18px]" aria-hidden="true" />
              {alertCount > 0 && (
                <span className="absolute top-1.5 right-1.5 min-w-[18px] h-[18px] px-1 rounded-full bg-danger text-danger-fg text-[11px] font-bold leading-[18px] text-center tabular">
                  {alertCount > 99 ? '99+' : alertCount}
                </span>
              )}
            </Link>
          )}
          {showSimulate && (
            <>
              <Button size="sm" variant="secondary" icon={Radio} loading={simulating} onClick={simulate} className="hidden sm:inline-flex">
                Simulate live
              </Button>
              {/* compact form on phones so the action stays reachable */}
              <IconButton icon={Radio} label="Simulate a live transaction" onClick={simulate} disabled={simulating} className="sm:hidden" />
            </>
          )}
        </div>
      </div>
    </header>
  );
}
