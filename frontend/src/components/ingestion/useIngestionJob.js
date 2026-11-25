import { useEffect, useRef, useState } from 'react';
import { ingestionApi, getErrorMessage } from '../../api/client';
import { connectivity } from '../../api/connectivity';
import { isTerminalJob } from './jobModel';

export const JOB_POLL_INTERVAL_MS = 1000;

/** Statuses after which polling one job is pointless (gone, or not ours to see). */
const STOP_ON_HTTP = new Set([401, 403, 404]);

/**
 * Follows one ingestion job: GET /api/ingestion/jobs/{id} every `intervalMs` until it is COMPLETED or FAILED.
 * Requests never overlap (the next one is scheduled after the previous answered), no request is sent while the
 * backend is unreachable or the tab is hidden, and polling stops on unmount.
 * `onFinished(job)` fires once when the job reaches a terminal state.
 */
export function useIngestionJob(jobId, { initialJob = null, intervalMs = JOB_POLL_INTERVAL_MS, onFinished } = {}) {
  const [job, setJob] = useState(initialJob);
  const [error, setError] = useState(null);
  const onFinishedRef = useRef(onFinished);
  onFinishedRef.current = onFinished;

  useEffect(() => {
    if (jobId === null || jobId === undefined) return undefined;
    let cancelled = false;
    let timer = null;

    const tick = async () => {
      const hidden = typeof document !== 'undefined' && document.visibilityState === 'hidden';
      if (!connectivity.isReachable() || hidden) {
        timer = setTimeout(tick, intervalMs); // wait; the banner already tells the user the server is unreachable
        return;
      }
      try {
        const res = await ingestionApi.getJob(jobId);
        if (cancelled) return;
        const next = res?.data || null;
        setJob(next);
        setError(null);
        if (isTerminalJob(next)) {
          onFinishedRef.current?.(next);
          return;
        }
      } catch (err) {
        if (cancelled) return;
        setError(getErrorMessage(err, 'Job status could not be loaded.'));
        if (STOP_ON_HTTP.has(err?.response?.status)) return;
      }
      timer = setTimeout(tick, intervalMs);
    };

    timer = setTimeout(tick, intervalMs);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [jobId, intervalMs]);

  return { job, error };
}
