import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import { getStoredUser, saveSession, clearSession, getToken } from '../auth/session';
import { authApi, SESSION_EXPIRED_EVENT, PASSWORD_CHANGE_REQUIRED_EVENT } from '../api/client';
import { useToast } from '../components/Toast';

export const SESSION_EXPIRED_NOTICE = 'Your session has expired. Please sign in again.';

const SessionContext = createContext(null);

/**
 * Owns the signed-in staff profile (never the password) and the session lifecycle:
 * login, logout (server-side token revocation), /auth/me revalidation, session-expiry and
 * forced-password-change events raised by the API client. `sessionKey` changes on every
 * login/logout so the workspace can discard all in-memory telemetry (shared NOC screens).
 */
export function SessionProvider({ children }) {
  const toast = useToast();
  const [user, setUser] = useState(() => getStoredUser());
  const [notice, setNotice] = useState(null);
  const [sessionKey, setSessionKey] = useState(0);

  const endSession = useCallback((message) => {
    setUser(null);
    setNotice(message);
    setSessionKey((k) => k + 1);
  }, []);

  useEffect(() => {
    const onExpired = () => endSession(SESSION_EXPIRED_NOTICE);
    const onPasswordChangeRequired = () => setUser((u) => (u ? { ...u, passwordChangeRequired: true } : u));
    window.addEventListener(SESSION_EXPIRED_EVENT, onExpired);
    window.addEventListener(PASSWORD_CHANGE_REQUIRED_EVENT, onPasswordChangeRequired);
    return () => {
      window.removeEventListener(SESSION_EXPIRED_EVENT, onExpired);
      window.removeEventListener(PASSWORD_CHANGE_REQUIRED_EVENT, onPasswordChangeRequired);
    };
  }, [endSession]);

  // Revalidate the stored session with the server and refresh roles/permissions
  const username = user?.username;
  useEffect(() => {
    if (!username) return undefined;
    let cancelled = false;
    authApi
      .getMe()
      .then((res) => {
        if (cancelled || res?.data?.username !== username) return;
        setUser(saveSession(res.data));
      })
      .catch(() => {
        // 401 is handled globally by the interceptor; other errors keep the current session
      });
    return () => {
      cancelled = true;
    };
  }, [username]);

  const loginSucceeded = useCallback((profile) => {
    setNotice(null);
    setSessionKey((k) => k + 1);
    setUser(profile);
  }, []);

  const logout = useCallback(() => {
    const token = getToken();
    if (token) authApi.logout(token).catch(() => {});
    clearSession();
    endSession(null);
  }, [endSession]);

  const passwordChanged = useCallback(
    (authResponse) => {
      setUser(saveSession(authResponse));
      toast.success('Password updated successfully.');
    },
    [toast]
  );

  const value = useMemo(
    () => ({ user, notice, sessionKey, loginSucceeded, logout, passwordChanged }),
    [user, notice, sessionKey, loginSucceeded, logout, passwordChanged]
  );
  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession() {
  const ctx = useContext(SessionContext);
  if (!ctx) throw new Error('useSession must be used inside <SessionProvider>');
  return ctx;
}
