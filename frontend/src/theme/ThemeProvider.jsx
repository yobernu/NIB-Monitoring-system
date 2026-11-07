import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import { getThemePreference, setThemePreference } from '../state/preferences';

const ThemeContext = createContext({ theme: 'light', preference: 'system', setPreference: () => {}, toggle: () => {} });

function systemPrefersDark() {
  try {
    return window.matchMedia?.('(prefers-color-scheme: dark)').matches === true;
  } catch {
    return false;
  }
}

/**
 * Light / dark theme. Default follows the operating system; an explicit choice is remembered.
 * The resolved theme is applied as the `dark` class on <html> (Tailwind darkMode: 'class').
 */
export function ThemeProvider({ children }) {
  const [preference, setPreferenceState] = useState(getThemePreference);
  const [systemDark, setSystemDark] = useState(systemPrefersDark);

  useEffect(() => {
    const mq = window.matchMedia?.('(prefers-color-scheme: dark)');
    if (!mq) return undefined;
    const onChange = (e) => setSystemDark(e.matches);
    mq.addEventListener?.('change', onChange);
    return () => mq.removeEventListener?.('change', onChange);
  }, []);

  const theme = preference === 'system' ? (systemDark ? 'dark' : 'light') : preference;

  useEffect(() => {
    document.documentElement.classList.toggle('dark', theme === 'dark');
  }, [theme]);

  const setPreference = useCallback((next) => {
    setThemePreference(next);
    setPreferenceState(next);
  }, []);

  const toggle = useCallback(() => setPreference(theme === 'dark' ? 'light' : 'dark'), [setPreference, theme]);

  const value = useMemo(() => ({ theme, preference, setPreference, toggle }), [theme, preference, setPreference, toggle]);
  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>;
}

export function useTheme() {
  return useContext(ThemeContext);
}
