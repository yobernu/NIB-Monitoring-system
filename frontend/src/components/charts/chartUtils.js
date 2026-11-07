import { useMemo } from 'react';
import { useTheme } from '../../theme/ThemeProvider';

/** Design tokens charts need (names of CSS variables defined in src/index.css). */
const TOKENS = ['info', 'warning', 'danger', 'critical', 'success', 'primary', 'accent', 'muted', 'subtle', 'line', 'fg', 'surface'];

/**
 * Resolves design-token CSS variables ("R G B" channels) to concrete `rgb(r g b)` strings.
 * SVG presentation attributes (Recharts `fill`/`stroke`) do not reliably support var(), so the
 * values are read from the document and re-read whenever the theme changes.
 */
export function useChartColors() {
  const { theme } = useTheme();
  return useMemo(() => {
    const colors = {};
    let styles = null;
    try {
      styles = window.getComputedStyle(document.documentElement);
    } catch {
      styles = null;
    }
    TOKENS.forEach((name) => {
      const raw = styles?.getPropertyValue(`--${name}`)?.trim();
      colors[name] = raw ? `rgb(${raw})` : 'currentColor';
    });
    return colors;
    // theme is the trigger for re-reading the variables
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [theme]);
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** Parses the backend bucket timestamp ('YYYY-MM-DDTHH:mm:ss', local time) without timezone shifts. */
function parts(bucketStart) {
  const m = /^(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2}))?/.exec(String(bucketStart || ''));
  if (!m) return null;
  return { month: Number(m[2]), day: Number(m[3]), hour: m[4] ?? '00', minute: m[5] ?? '00' };
}

/** Axis label for a bucket: "14:00" for hourly buckets, "Oct 3" for daily buckets. */
export function bucketLabel(bucketStart, bucket) {
  const p = parts(bucketStart);
  if (!p) return String(bucketStart ?? '');
  if (bucket === 'HOUR') return `${p.hour}:${p.minute}`;
  return `${MONTHS[p.month - 1]} ${p.day}`;
}

/** Long label used in tooltips and screen-reader tables. */
export function bucketLongLabel(bucketStart, bucket) {
  const p = parts(bucketStart);
  if (!p) return String(bucketStart ?? '');
  const date = `${MONTHS[p.month - 1]} ${p.day}`;
  return bucket === 'HOUR' ? `${date}, ${p.hour}:${p.minute}` : date;
}

export const toNumber = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
};

export function formatCount(v) {
  return toNumber(v).toLocaleString();
}
