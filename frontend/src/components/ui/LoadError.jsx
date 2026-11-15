import React from 'react';
import { AlertTriangle, RotateCw } from 'lucide-react';
import Button from './Button';
import { cx } from './cx';

/**
 * Full-size placeholder when data could not be loaded and there is nothing to show yet.
 * The message comes from the API error body (never a stack trace).
 */
export function ErrorState({ title = 'Could not load this data', message, onRetry, retrying = false, className = '' }) {
  return (
    <div role="alert" className={cx('flex flex-col items-center justify-center text-center py-10 px-4', className)}>
      <span className="inline-flex h-11 w-11 items-center justify-center rounded-full bg-danger-soft text-danger mb-3">
        <AlertTriangle className="w-5 h-5" aria-hidden="true" />
      </span>
      <p className="text-sm font-medium text-fg">{title}</p>
      {message && <p className="text-sm text-muted mt-1 max-w-md">{message}</p>}
      {onRetry && (
        <Button size="sm" variant="secondary" icon={RotateCw} loading={retrying} onClick={onRetry} className="mt-4">
          Retry
        </Button>
      )}
    </div>
  );
}

/** Slim notice shown above data that is still displayed after a refresh failed. */
export function StaleDataNotice({ message, onRetry, retrying = false, className = '' }) {
  return (
    <div
      role="alert"
      className={cx('flex flex-wrap items-center gap-3 rounded-xl border border-warning/30 bg-warning-soft px-4 py-2.5 text-sm', className)}
    >
      <AlertTriangle className="w-4 h-4 shrink-0 text-warning" aria-hidden="true" />
      <p className="min-w-0 flex-1 text-fg">
        <span className="font-medium">Showing the last loaded data.</span> {message}
      </p>
      {onRetry && (
        <Button size="xs" variant="secondary" icon={RotateCw} loading={retrying} onClick={onRetry}>
          Retry
        </Button>
      )}
    </div>
  );
}

/** `ErrorState` when nothing is loaded yet, otherwise `StaleDataNotice` (the last good data stays visible). */
export function LoadError({ error, hasData, onRetry, retrying, title, className }) {
  if (!error) return null;
  return hasData ? (
    <StaleDataNotice message={error} onRetry={onRetry} retrying={retrying} className={className} />
  ) : (
    <ErrorState title={title} message={error} onRetry={onRetry} retrying={retrying} className={className} />
  );
}
