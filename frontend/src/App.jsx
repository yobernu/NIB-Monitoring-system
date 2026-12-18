import React, { Suspense, lazy } from 'react';
import { BrowserRouter, Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { ThemeProvider } from './theme/ThemeProvider';
import { ToastProvider } from './components/Toast';
import { SessionProvider, useSession, SESSION_EXPIRED_NOTICE } from './state/SessionProvider';
import AppLayout from './layout/AppLayout';
import { RequireAuth, RequireTab } from './layout/RequireAuth';
import LoginPage from './components/LoginPage';
import NotFoundPage from './pages/NotFoundPage';
import { Skeleton } from './components/ui';
import BackendUnreachableBanner from './components/BackendUnreachableBanner';

// Route-level code splitting: each page (and heavy deps such as the chart library) loads on demand
const OverviewPage = lazy(() => import('./pages/OverviewPage'));
const TransactionsPage = lazy(() => import('./pages/TransactionsPage'));
const LogsPage = lazy(() => import('./pages/LogsPage'));
const ServersPage = lazy(() => import('./pages/ServersPage'));
const AlertsPage = lazy(() => import('./pages/AlertsPage'));
const UsersAdminPage = lazy(() => import('./pages/UsersAdminPage'));
const IncidentsPage = lazy(() => import('./pages/IncidentsPage'));
const AuditPage = lazy(() => import('./pages/AuditPage'));
const IngestionPage = lazy(() => import('./pages/IngestionPage'));
const RetentionPage = lazy(() => import('./pages/RetentionPage'));
const SettingsPage = lazy(() => import('./pages/SettingsPage'));

function PageFallback() {
  return (
    <div role="status" aria-label="Loading page" className="space-y-4">
      <Skeleton className="h-6 w-48" />
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {[0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-28 rounded-2xl" />)}
      </div>
      <Skeleton className="h-72 rounded-2xl" />
    </div>
  );
}

const page = (tab, Component) => (
  <RequireTab tab={tab}>
    <Suspense fallback={<PageFallback />}>
      <Component />
    </Suspense>
  </RequireTab>
);

export { SESSION_EXPIRED_NOTICE };

/** Public login route; an already signed-in user is sent to where they were going (or the overview). */
function LoginRoute() {
  const { user, notice, loginSucceeded } = useSession();
  const location = useLocation();
  const navigate = useNavigate();
  const from = typeof location.state?.from === 'string' && location.state.from.startsWith('/') ? location.state.from : '/';
  if (user) return <Navigate to={from} replace />;
  return (
    <LoginPage
      notice={notice}
      onLoginSuccess={(profile) => {
        loginSucceeded(profile);
        navigate(from, { replace: true });
      }}
    />
  );
}

export function AppRoutes() {
  return (
    <Routes>
      <Route path="/login" element={<LoginRoute />} />
      <Route element={<RequireAuth />}>
        <Route element={<AppLayout />}>
          <Route index element={page('dashboard', OverviewPage)} />
          <Route path="transactions" element={page('transactions', TransactionsPage)} />
          <Route path="logs" element={page('logs', LogsPage)} />
          <Route path="servers" element={page('servers', ServersPage)} />
          <Route path="alerts" element={page('alerts', AlertsPage)} />
          <Route path="incidents" element={page('incidents', IncidentsPage)} />
          <Route path="ingestion" element={page('ingestion', IngestionPage)} />
          <Route path="users" element={page('users', UsersAdminPage)} />
          <Route path="audit" element={page('audit', AuditPage)} />
          <Route path="retention" element={page('retention', RetentionPage)} />
          <Route path="settings" element={page('settings', SettingsPage)} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Route>
    </Routes>
  );
}

export default function App() {
  return (
    <BrowserRouter>
      <ThemeProvider>
        <ToastProvider>
          <BackendUnreachableBanner />
          <SessionProvider>
            <AppRoutes />
          </SessionProvider>
        </ToastProvider>
      </ThemeProvider>
    </BrowserRouter>
  );
}
