import React, { createContext, useContext, useMemo } from 'react';
import { hasPermission, hasRole, isAdmin } from './permissions';

const AuthContext = createContext({ user: null });

export function AuthProvider({ user, children }) {
  const value = useMemo(() => ({ user: user || null }), [user]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

/**
 * Current staff user + permission checks. Outside a provider there is no user,
 * so every check is denied (least privilege by default).
 */
export function useAuth() {
  const { user } = useContext(AuthContext);
  return useMemo(
    () => ({
      user,
      can: (permission) => hasPermission(user, permission),
      hasRole: (role) => hasRole(user, role),
      isAdmin: isAdmin(user),
    }),
    [user]
  );
}
