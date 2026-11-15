import React, { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { WifiOff } from 'lucide-react';
import { Button } from './ui';
import { connectivity, checkBackendHealth, HEALTH_CHECK_INTERVAL_MS } from '../api/connectivity';

/** Current backend reachability ({ reachable, since }). */
export function useConnectivity() {
  return useSyncExternalStore(connectivity.subscribe, connectivity.getSnapshot);
}

/**
 * Global "backend unreachable" banner. Shown after a network failure or a 502/503/504 from the proxy
 * (never for 401/403 or other business errors). While shown, data polling is paused and the public
 * liveness probe is checked every 10 s; the banner hides itself as soon as the server answers again.
 */
export default function BackendUnreachableBanner({ intervalMs = HEALTH_CHECK_INTERVAL_MS }) {
  const { reachable } = useConnectivity();
  const [checking, setChecking] = useState(false);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  const check = useCallback(async () => {
    setChecking(true);
    // resolved at call time so tests (and polyfills) can replace window.fetch
    const up = await checkBackendHealth((...args) => globalThis.fetch(...args));
    if (!mounted.current) return;
    setChecking(false);
    if (up) connectivity.markReachable();
  }, []);

  useEffect(() => {
    if (reachable) return undefined;
    const id = setInterval(check, intervalMs);
    return () => clearInterval(id);
  }, [reachable, check, intervalMs]);

  if (reachable) return null;
  return (
    <div
      role="alert"
      className="fixed top-3 left-1/2 z-[70] flex w-[calc(100%-2rem)] max-w-xl -translate-x-1/2 items-start gap-3 rounded-xl border border-danger/30 bg-danger-soft px-4 py-3 text-sm text-danger shadow-pop"
    >
      <WifiOff className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
      <div className="min-w-0 flex-1">
        <p className="font-semibold">Cannot reach the NiB Monitor server</p>
        <p className="mt-0.5 text-fg">
          Data on screen may be out of date. Automatic refresh is paused; the connection is checked every {Math.round(intervalMs / 1000)} seconds.
        </p>
      </div>
      <Button size="xs" variant="secondary" loading={checking} onClick={check} className="shrink-0">
        Retry now
      </Button>
    </div>
  );
}
