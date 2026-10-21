import React, { useState, useEffect } from 'react';
import Navbar from './components/Navbar';
import MetricsTicker from './components/MetricsTicker';
import ServerCards from './components/ServerCards';
import SystemHealthTicker from './components/SystemHealthTicker';
import LogViewer from './components/LogViewer';
import TransactionModal from './components/TransactionModal';
import TransactionLedger from './components/TransactionLedger';
import ChatbotDrawer from './components/ChatbotDrawer';
import AlertsViewer from './components/AlertsViewer';
import UsersPage from './components/UsersPage';
import LoginPage from './components/LoginPage';
import BeeLogo from './components/BeeLogo';
import { logsApi, serversApi, alertsApi, transactionsApi } from './api/client';
import { Activity, Server, ListFilter, ShieldCheck, Zap, ArrowRight, Shield } from 'lucide-react';

export default function App() {
  // Authentication State
  const [currentUser, setCurrentUser] = useState(() => {
    try {
      const stored = localStorage.getItem('nib_user');
      return stored ? JSON.parse(stored) : null;
    } catch {
      return null;
    }
  });

  const [activeTab, setActiveTab] = useState('dashboard');
  const [stats, setStats] = useState(null);
  const [txStats, setTxStats] = useState(null);
  const [servers, setServers] = useState([]);
  const [logs, setLogs] = useState([]);
  const [alerts, setAlerts] = useState([]);
  const [loadingLogs, setLoadingLogs] = useState(false);
  const [currentPage, setCurrentPage] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [totalItems, setTotalItems] = useState(0);

  const [filters, setFilters] = useState({
    mode: 'ALL',
    serverName: 'ALL',
    logLevel: 'ALL',
    search: '',
    businessOnly: false,
  });

  const [selectedTxTrace, setSelectedTxTrace] = useState(null);
  const [isChatOpen, setIsChatOpen] = useState(false);

  // Logout handler
  const handleLogout = () => {
    localStorage.removeItem('nib_token');
    localStorage.removeItem('nib_user');
    setCurrentUser(null);
  };

  // Load telemetry data (both Logs and Transactions)
  const loadStats = async () => {
    if (!currentUser) return;
    try {
      const [logRes, txRes] = await Promise.all([
        logsApi.getStats(),
        transactionsApi.getStats().catch(() => ({ data: null }))
      ]);
      setStats(logRes.data);
      if (txRes && txRes.data) {
        setTxStats(txRes.data);
      }
    } catch (err) {
      console.error('Failed to load stats', err);
    }
  };

  const loadServers = async () => {
    if (!currentUser) return;
    try {
      const res = await serversApi.getServers();
      setServers(res.data);
    } catch (err) {
      console.error('Failed to load servers', err);
    }
  };

  const loadAlerts = async () => {
    if (!currentUser) return;
    try {
      const res = await alertsApi.getAlerts({ page: 0, size: 15 });
      const data = res.data;
      setAlerts(Array.isArray(data) ? data : (data.alerts || []));
    } catch (err) {
      console.error('Failed to load alerts', err);
    }
  };

  const loadLogs = async (page = 0, currentFilters = filters, isSilent = false) => {
    if (!currentUser) return;
    if (!isSilent) {
      setLoadingLogs(true);
    }
    try {
      const params = {
        page,
        size: 20,
      };

      if (currentFilters.mode === 'ONLINE') {
        params.isOnline = true;
      } else if (currentFilters.mode === 'HISTORY') {
        params.isOnline = false;
      }

      if (currentFilters.serverName && currentFilters.serverName !== 'ALL') {
        params.serverName = currentFilters.serverName;
      }

      if (currentFilters.logLevel && currentFilters.logLevel !== 'ALL') {
        params.logLevel = currentFilters.logLevel;
      }

      if (currentFilters.search) {
        params.search = currentFilters.search;
      }

      if (currentFilters.businessOnly) {
        params.businessOnly = true;
      }

      const res = await logsApi.getLogs(params);
      setLogs(res.data.logs || []);
      setCurrentPage(res.data.currentPage || 0);
      setTotalPages(res.data.totalPages || 1);
      setTotalItems(res.data.totalItems || 0);
    } catch (err) {
      console.error('Failed to load logs', err);
    } finally {
      if (!isSilent) {
        setLoadingLogs(false);
      }
    }
  };

  const refreshAll = () => {
    loadStats();
    loadServers();
    loadAlerts();
    loadLogs(currentPage, filters, false);
  };

  // Real-time telemetry polling interval (auto-refreshes dashboard & logs every 4 seconds)
  useEffect(() => {
    if (!currentUser) return;

    refreshAll();
    const interval = setInterval(() => {
      loadStats();
      loadServers();
      loadAlerts();
      loadLogs(currentPage, filters, true); // Silent background poll
    }, 4000);

    return () => clearInterval(interval);
  }, [currentUser, currentPage, filters]);

  // Filter change handler
  const handleFilterChange = (key, val) => {
    const updated = { ...filters, [key]: val };
    setFilters(updated);
    setCurrentPage(0);
    loadLogs(0, updated);
  };

  // Inspect specific server
  const handleSelectServer = (serverName) => {
    const updated = { ...filters, serverName };
    setFilters(updated);
    setActiveTab('logs');
    loadLogs(0, updated);
  };

  // Update server health status
  const handleUpdateServerStatus = async (serverName, newStatus) => {
    try {
      await serversApi.updateStatus(serverName, newStatus);
      loadServers();
    } catch (err) {
      alert('Failed to update server status: ' + err.message);
    }
  };

  // Select Transaction Trace
  const handleSelectTx = async (txId) => {
    try {
      const res = await transactionsApi.getTrace(txId);
      setSelectedTxTrace(res.data);
    } catch (err) {
      alert('Transaction trace not found: ' + txId);
    }
  };

  // View correlated logs for a specific transaction
  const handleViewCorrelatedLogs = (txId) => {
    const updated = { ...filters, search: txId };
    setFilters(updated);
    setActiveTab('logs');
    loadLogs(0, updated);
  };

  // Simulate Live Stream
  const handleSimulateLive = async () => {
    try {
      await logsApi.simulateLiveLog();
      const updated = { ...filters, mode: 'ONLINE' };
      setFilters(updated);
      refreshAll();
    } catch (err) {
      alert('Failed to simulate live log: ' + err.message);
    }
  };

  // If unauthenticated, render the Nib Bank Login Screen
  if (!currentUser) {
    return <LoginPage onLoginSuccess={(userData) => setCurrentUser(userData)} />;
  }

  const unacknowledgedAlertCount = Number(
    stats?.activeAlerts ?? (Array.isArray(alerts) ? alerts.filter(a => a && !a.acknowledged).length : 0)
  ) || 0;

  return (
    <div className="min-h-screen golden-honeycomb-bg text-stone-100 flex flex-col font-sans relative selection:bg-[#D4AF37]/30 selection:text-white">
      
      {/* Background Ambient Honeycomb Watermark */}
      <div className="fixed bottom-8 right-8 pointer-events-none opacity-25 hover:opacity-40 transition-opacity z-0 hidden lg:block">
        <BeeLogo className="w-20 h-20" animated={true} />
      </div>

      {/* Top Navbar */}
      <Navbar
        activeTab={activeTab}
        setActiveTab={setActiveTab}
        onOpenChat={() => setIsChatOpen(true)}
        onSimulateLive={handleSimulateLive}
        alertCount={unacknowledgedAlertCount}
        onRefresh={refreshAll}
        currentUser={currentUser}
        onLogout={handleLogout}
      />

      {/* Main Content Area */}
      <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-6 relative z-10">
        
        {/* Comprehensive Operational Metrics Ticker (Both Logs and Transactions) */}
        <MetricsTicker logStats={stats} txStats={txStats} />

        {/* Content based on Active Tab */}
        {activeTab === 'dashboard' && (
          <div className="space-y-6">
            
            {/* Streamlined Compact System Health & Node Status Ticker (Non-redundant) */}
            <SystemHealthTicker
              servers={servers}
              onNavigateServers={() => setActiveTab('servers')}
              onLogUploaded={refreshAll}
            />

            {/* Live & Historical Logs Table */}
            <div>
              <div className="flex items-center justify-between mb-3">
                <div>
                  <h2 className="text-xl font-black text-white flex items-center space-x-2.5">
                    <div className="p-1 rounded-lg bg-[#D4AF37]/15 border border-[#D4AF37]/30">
                      <ListFilter className="w-4 h-4 text-[#D4AF37]" />
                    </div>
                    <span>Banking Logs & Transactions</span>
                  </h2>
                  <p className="text-xs text-[#A89F9E] font-medium mt-0.5">
                    Explicit server origin attribution with Online & History modes
                  </p>
                </div>
              </div>

              <LogViewer
                logs={logs}
                totalItems={totalItems}
                totalPages={totalPages}
                currentPage={currentPage}
                onPageChange={(p) => {
                  setCurrentPage(p);
                  loadLogs(p, filters);
                }}
                filters={filters}
                onFilterChange={handleFilterChange}
                onSelectTx={handleSelectTx}
                loading={loadingLogs}
              />
            </div>
          </div>
        )}

        {/* Dedicated Core Business Transactions Ledger Tab */}
        {activeTab === 'transactions' && (
          <TransactionLedger
            onSelectTx={handleSelectTx}
            onViewLogs={handleViewCorrelatedLogs}
          />
        )}

        {/* Dedicated Servers Management Tab (Full Interactive Cards) */}
        {activeTab === 'servers' && (
          <div>
            <div className="mb-4">
              <h2 className="text-xl font-black text-white flex items-center space-x-2.5">
                <div className="p-1 rounded-lg bg-[#D4AF37]/15 border border-[#D4AF37]/30">
                  <Server className="w-4 h-4 text-[#D4AF37]" />
                </div>
                <span>Dedicated Servers Management</span>
              </h2>
              <p className="text-xs text-[#A89F9E] font-medium mt-0.5">
                Core banking nodes, protocol formats, ping heartbeats, error rates, and manual log uploads
              </p>
            </div>

            <ServerCards
              servers={servers}
              onSelectServer={handleSelectServer}
              onUpdateStatus={handleUpdateServerStatus}
              onLogUploaded={refreshAll}
            />

            <div className="mt-8">
              <h3 className="text-sm font-bold text-white mb-2 flex items-center space-x-2">
                <span className="w-2 h-2 rounded-full bg-[#D4AF37]"></span>
                <span>Logs originating from selected servers:</span>
              </h3>
              <LogViewer
                logs={logs}
                totalItems={totalItems}
                totalPages={totalPages}
                currentPage={currentPage}
                onPageChange={(p) => {
                  setCurrentPage(p);
                  loadLogs(p, filters);
                }}
                filters={filters}
                onFilterChange={handleFilterChange}
                onSelectTx={handleSelectTx}
                loading={loadingLogs}
              />
            </div>
          </div>
        )}

        {/* Dynamic RBAC & User Administration Tab */}
        {activeTab === 'users' && (
          <UsersPage />
        )}

        {/* Dedicated Logs & Transaction Explorer Tab */}
        {activeTab === 'logs' && (
          <div>
            <div className="mb-4">
              <h2 className="text-xl font-black text-white flex items-center space-x-2.5">
                <div className="p-1 rounded-lg bg-[#D4AF37]/15 border border-[#D4AF37]/30">
                  <ListFilter className="w-4 h-4 text-[#D4AF37]" />
                </div>
                <span>Transactions & Log Explorer</span>
              </h2>
              <p className="text-xs text-[#A89F9E] font-medium mt-0.5">
                Filter by server origin, severity, or toggle Online/History modes
              </p>
            </div>

            <LogViewer
              logs={logs}
              totalItems={totalItems}
              totalPages={totalPages}
              currentPage={currentPage}
              onPageChange={(p) => {
                setCurrentPage(p);
                loadLogs(p, filters);
              }}
              filters={filters}
              onFilterChange={handleFilterChange}
              onSelectTx={handleSelectTx}
              loading={loadingLogs}
            />
          </div>
        )}

        {/* Automated Alerts Tab */}
        {activeTab === 'alerts' && (
          <AlertsViewer
            alerts={alerts}
            onAlertUpdated={refreshAll}
          />
        )}

      </main>

      {/* Multi-Hop Transaction Correlation Modal */}
      {selectedTxTrace && (
        <TransactionModal
          trace={selectedTxTrace}
          onClose={() => setSelectedTxTrace(null)}
          onViewCorrelatedLogs={handleViewCorrelatedLogs}
        />
      )}

      {/* Conversational Chatbot Assistant Drawer */}
      <ChatbotDrawer
        isOpen={isChatOpen}
        onClose={() => setIsChatOpen(false)}
        onSelectTx={(txId) => {
          setIsChatOpen(false);
          handleSelectTx(txId);
        }}
      />

      {/* Footer */}
      <footer className="bg-[#1A1210]/90 backdrop-blur-xl border-t border-[#D4AF37]/25 py-4 text-center text-xs text-[#A89F9E] shadow-2xl mt-8">
        <div className="max-w-7xl mx-auto px-4 flex flex-col sm:flex-row items-center justify-between gap-2">
          <div className="flex items-center space-x-2">
            <span className="font-extrabold text-[#D4AF37] tracking-wider">NIB BANK (S.C.)</span>
            <span className="text-[#A89F9E]">• Enterprise IT & NOC Operations</span>
          </div>
          <div className="flex items-center space-x-2 text-[11px] text-[#A89F9E]">
            <ShieldCheck className="w-3.5 h-3.5 text-[#D4AF37]" />
            <span className="font-medium">Dynamic RBAC & PII Masking Active</span>
          </div>
        </div>
      </footer>

    </div>
  );
}
