import { CheckCircle2, PlayCircle, RotateCcw, Archive } from 'lucide-react';

export const INCIDENT_STATUSES = Object.freeze(['OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED']);
export const INCIDENT_SEVERITIES = Object.freeze(['CRITICAL', 'HIGH', 'MEDIUM', 'LOW']);
export const NOTE_MAX_LENGTH = 2000;
export const SUMMARY_MAX_LENGTH = 2000;

export const STATUS_TONES = Object.freeze({
  OPEN: 'danger',
  INVESTIGATING: 'warning',
  RESOLVED: 'success',
  CLOSED: 'neutral',
});

export const STATUS_LABELS = Object.freeze({
  OPEN: 'Open',
  INVESTIGATING: 'Investigating',
  RESOLVED: 'Resolved',
  CLOSED: 'Closed',
});

/**
 * Workflow actions available from a status (API contract):
 * OPEN -> INVESTIGATING -> RESOLVED -> CLOSED, RESOLVED -> OPEN (reopen); CLOSED is terminal.
 */
export function transitionsFor(status) {
  switch ((status || '').toUpperCase()) {
    case 'OPEN':
      return [{ to: 'INVESTIGATING', label: 'Start investigation', icon: PlayCircle, variant: 'primary' }];
    case 'INVESTIGATING':
      return [{ to: 'RESOLVED', label: 'Mark resolved', icon: CheckCircle2, variant: 'primary' }];
    case 'RESOLVED':
      return [
        { to: 'CLOSED', label: 'Close incident', icon: Archive, variant: 'primary' },
        { to: 'OPEN', label: 'Reopen', icon: RotateCcw, variant: 'secondary' },
      ];
    default:
      return [];
  }
}

export const isClosed = (status) => (status || '').toUpperCase() === 'CLOSED';

const NOTE_LINE = /^\[(\d{4}-\d{2}-\d{2} \d{2}:\d{2}(?::\d{2})?) - ([^\]]+)\]\s?(.*)$/;

/**
 * Splits the backend's investigation notes ("[yyyy-MM-dd HH:mm:ss - user] text" per line) into entries.
 * Lines that do not follow the format are kept as unattributed entries; continuation lines are appended.
 */
export function parseNotes(text) {
  if (!text || typeof text !== 'string') return [];
  const entries = [];
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trimEnd();
    if (!line.trim()) continue;
    const m = NOTE_LINE.exec(line.trim());
    if (m) {
      entries.push({ at: m[1], author: m[2].trim(), text: m[3] });
    } else if (entries.length > 0 && !entries[entries.length - 1].raw) {
      entries[entries.length - 1].text += `\n${line.trim()}`;
    } else {
      entries.push({ at: null, author: null, text: line.trim(), raw: true });
    }
  }
  return entries;
}

/** "2026-10-01T10:15:30.123" -> "2026-10-01 10:15" (or with seconds). */
export function formatDateTime(value, withSeconds = false) {
  if (!value) return '—';
  const s = String(value).replace('T', ' ');
  return s.substring(0, withSeconds ? 19 : 16);
}

/** Server node identifier as delivered by GET /api/servers. */
export const nodeName = (server) => server?.name || server?.serverName || null;
