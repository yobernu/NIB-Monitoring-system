import { useEffect, useState } from 'react';

/**
 * Returns `value` once it has stopped changing for `delayMs`.
 * When `applyImmediately(value)` is true (e.g. a cleared search box) the new value is returned at once,
 * without waiting and without an intermediate render that still shows the stale value.
 */
export function useDebouncedValue(value, delayMs, applyImmediately) {
  const [debounced, setDebounced] = useState(value);
  const immediate = typeof applyImmediately === 'function' && applyImmediately(value);

  useEffect(() => {
    if (immediate) {
      setDebounced(value);
      return undefined;
    }
    const id = setTimeout(() => setDebounced(value), delayMs);
    return () => clearTimeout(id);
  }, [value, delayMs, immediate]);

  return immediate ? value : debounced;
}
