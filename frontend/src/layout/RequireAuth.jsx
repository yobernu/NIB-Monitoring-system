import React from 'react';
import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useSession } from '../state/SessionProvider';
import { visibleTabs } from '../auth/permissions';
import ChangePasswordDialog from '../components/ChangePasswordDialog';
import NoAccessPage from '../pages/NoAccessPage';
import { TAB_PATHS } from './navigation';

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

/** Route-level permission guard: a page the user may not see redirects to the first allowed page. */
export function RequireTab({ tab, children }) {
  const { user } = useSession();
  const allowed = visibleTabs(user);
  if (allowed.includes(tab)) return children;
  if (allowed.length === 0) return <NoAccessPage />;
  return <Navigate to={TAB_PATHS[allowed[0]]} replace />;
}
