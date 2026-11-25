import React from 'react';
import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useSession } from '../state/SessionProvider';
import { visibleTabs } from '../auth/permissions';
import ChangePasswordDialog from '../components/ChangePasswordDialog';
import NoAccessPage from '../pages/NoAccessPage';
import { TAB_PATHS, TAB_TITLES } from './navigation';

/**
 * Gate for every authenticated route:
 *  - no session            -> /login (remembering where the user wanted to go)
 *  - password change due   -> only the forced change dialog is rendered (no data is loaded)
 */
export function RequireAuth() {
  const { user, logout, passwordChanged } = useSession();
  const location = useLocation();

  if (!user) {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  }

  if (user.passwordChangeRequired === true) {
    return (
      <div className="min-h-screen bg-canvas">
        <ChangePasswordDialog forced username={user.username} onChanged={passwordChanged} onLogout={logout} />
      </div>
    );
  }

  return <Outlet />;
}

/**
 * Route-level permission guard: a page the user may not see is not loaded; the "No access" page says so and links to
 * the first page the user may open (UAT N-2) — a silent redirect would hide why the link did not work.
 */
export function RequireTab({ tab, children }) {
  const { user } = useSession();
  const allowed = visibleTabs(user);
  if (allowed.includes(tab)) return children;
  if (allowed.length === 0) return <NoAccessPage />;
  return <NoAccessPage pageTitle={TAB_TITLES[tab] || tab} homePath={TAB_PATHS[allowed[0]]} homeTitle={TAB_TITLES[allowed[0]]} />;
}
