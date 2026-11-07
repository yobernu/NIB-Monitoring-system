import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import Sidebar from './Sidebar';
import Topbar from './Topbar';
import { TAB_TITLES, tabForPath } from './navigation';
import { useSession } from '../state/SessionProvider';
import { TelemetryProvider, useTelemetry } from '../state/TelemetryProvider';
import { AuthProvider } from '../auth/AuthContext';
import { PERMISSIONS, hasPermission, visibleTabs, canSimulate } from '../auth/permissions';
import { getSidebarCollapsed, setSidebarCollapsed } from '../state/preferences';
import { logsApi, transactionsApi, getErrorMessage } from '../api/client';
import { useToast } from '../components/Toast';
import TransactionModal from '../components/TransactionModal';
import ChatbotDrawer from '../components/ChatbotDrawer';
import ChangePasswordDialog from '../components/ChangePasswordDialog';

const WorkspaceContext = createContext({
  openTrace: () => {},
  viewCorrelatedLogs: () => {},
  openChat: () => {},
  openChangePassword: () => {},
});

/** Cross-page actions provided by the shell (open a transaction trace, jump to correlated logs, ...). */
export function useWorkspace() {
  return useContext(WorkspaceContext);
}

/** Authenticated application frame: sidebar + top bar + routed page + global overlays. */
export default function AppLayout() {
  const { user, sessionKey } = useSession();
  const dataEnabled = hasPermission(user, PERMISSIONS.LOGS_VIEW);
  return (
    <AuthProvider user={user}>
      {/* key: a new session starts with no telemetry from the previous operator */}
      <TelemetryProvider key={sessionKey} enabled={dataEnabled}>
        <Shell />
      </TelemetryProvider>
    </AuthProvider>
  );
}

function Shell() {
  const { user, logout, passwordChanged } = useSession();
  const { stats, refreshAll } = useTelemetry();
  const toast = useToast();
  const navigate = useNavigate();
  const location = useLocation();

  const [collapsed, setCollapsed] = useState(getSidebarCollapsed);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [trace, setTrace] = useState(null);
  const [chatOpen, setChatOpen] = useState(false);
  const [passwordOpen, setPasswordOpen] = useState(false);
  const menuButtonRef = useRef(null);

  const allowedTabs = visibleTabs(user);
  const showChat = hasPermission(user, PERMISSIONS.CHAT_ACCESS);
  const showSimulate = canSimulate(user);
  const showAlerts = allowedTabs.includes('alerts');
  const alertCount = showAlerts ? Number(stats?.activeAlerts) || 0 : 0;
  const tab = tabForPath(location.pathname);
  const title = (tab && TAB_TITLES[tab]) || 'Not found';

  useEffect(() => {
    document.title = `${title} · Nib Bank NOC Monitor`;
  }, [title]);

  // Close the mobile drawer on navigation and on Escape; return focus to the menu button
  useEffect(() => {
    setDrawerOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    if (!drawerOpen) return undefined;
    const onKey = (e) => {
      if (e.key === 'Escape') {
        setDrawerOpen(false);
        menuButtonRef.current?.focus();
      }
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [drawerOpen]);

  const toggleCollapsed = () => {
    setCollapsed((c) => {
      setSidebarCollapsed(!c);
      return !c;
    });
  };

  const openTrace = useCallback(
    async (txId) => {
      try {
        const res = await transactionsApi.getTrace(txId);
        setTrace(res.data);
      } catch (err) {
        toast.error(err?.response?.status === 404 ? `Transaction trace not found: ${txId}` : getErrorMessage(err));
      }
    },
    [toast]
  );

  const viewCorrelatedLogs = useCallback(
    (txId) => {
      setTrace(null);
      navigate(`/logs?search=${encodeURIComponent(txId)}`);
    },
    [navigate]
  );

  const simulate = useCallback(async () => {
    if (!showSimulate) return;
    try {
      await logsApi.simulateLiveLog();
      toast.success('Simulated live transaction ingested.');
      refreshAll();
    } catch (err) {
      toast.error('Failed to simulate live log: ' + getErrorMessage(err));
    }
  }, [showSimulate, toast, refreshAll]);

  const workspace = useMemo(
    () => ({
      openTrace,
      viewCorrelatedLogs,
      openChat: () => setChatOpen(true),
      openChangePassword: () => setPasswordOpen(true),
    }),
    [openTrace, viewCorrelatedLogs]
  );

  const sidebarProps = {
    user,
    allowedTabs,
    badges: { alerts: alertCount },
    collapsed,
    onToggleCollapsed: toggleCollapsed,
    onOpenChat: () => setChatOpen(true),
    showChat,
    onChangePassword: () => setPasswordOpen(true),
    onLogout: logout,
  };

  return (
    <WorkspaceContext.Provider value={workspace}>
      <div className="min-h-screen bg-canvas text-fg">
        <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-[60] focus:rounded-lg focus:bg-surface focus:px-3 focus:py-2 focus:shadow-pop">
          Skip to content
        </a>

        {/* Desktop sidebar */}
        <aside className="hidden lg:block fixed inset-y-0 left-0 z-40 border-r border-line">
          <Sidebar {...sidebarProps} variant="desktop" />
        </aside>

        {/* Mobile / tablet drawer */}
        {drawerOpen && (
          <div className="lg:hidden fixed inset-0 z-50 flex" role="dialog" aria-modal="true" aria-label="Navigation">
            <button type="button" aria-label="Close navigation" className="absolute inset-0 bg-black/40 cursor-default" onClick={() => setDrawerOpen(false)} />
            <div className="relative h-full shadow-pop border-r border-line">
              <Sidebar {...sidebarProps} variant="drawer" onClose={() => { setDrawerOpen(false); menuButtonRef.current?.focus(); }} />
            </div>
          </div>
        )}

        <div className={collapsed ? 'lg:pl-[76px]' : 'lg:pl-[264px]'}>
          <Topbar
            title={title}
            onOpenMenu={() => setDrawerOpen(true)}
            menuButtonRef={menuButtonRef}
            onRefresh={refreshAll}
            showSimulate={showSimulate}
            onSimulate={simulate}
            alertCount={alertCount}
            showAlerts={showAlerts}
          />
          <main id="main" tabIndex={-1} className="px-4 sm:px-6 lg:px-8 py-6 max-w-[1600px] mx-auto focus:outline-none">
            <Outlet />
          </main>
        </div>

        {trace && <TransactionModal trace={trace} onClose={() => setTrace(null)} onViewCorrelatedLogs={viewCorrelatedLogs} />}

        {showChat && (
          <ChatbotDrawer
            isOpen={chatOpen}
            onClose={() => setChatOpen(false)}
            onSelectTx={(txId) => {
              setChatOpen(false);
              openTrace(txId);
            }}
          />
        )}

        {passwordOpen && (
          <ChangePasswordDialog
            username={user.username}
            onChanged={(res) => {
              passwordChanged(res);
              setPasswordOpen(false);
            }}
            onCancel={() => setPasswordOpen(false)}
          />
        )}
      </div>
    </WorkspaceContext.Provider>
  );
}
