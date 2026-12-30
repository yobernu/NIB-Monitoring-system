import { SEARCH_IN } from '../../hooks/useLogQuery';

export const MODE_OPTIONS = [
  { value: 'ALL', label: 'All' },
  { value: 'ONLINE', label: 'Online' },
  { value: 'HISTORY', label: 'History' },
];

export const LEVEL_OPTIONS = [
  { value: 'ALL', label: 'All levels' },
  { value: 'INFO', label: 'INFO' },
  { value: 'WARN', label: 'WARN' },
  { value: 'ERROR', label: 'ERROR' },
  { value: 'CRITICAL', label: 'CRITICAL' },
];

/** "Search in" strategies (GET /api/logs `searchIn`). */
export const SEARCH_IN_OPTIONS = [
  {
    value: SEARCH_IN.AUTO,
    label: 'Auto',
    placeholder: 'Search logs, TxID, account, phone...',
    hint: 'Searches message text, service/server names, transaction IDs, accounts and phone numbers (supports partial and suffix matches).',
  },
  {
    value: SEARCH_IN.TEXT,
    label: 'Message text',
    placeholder: 'Text, word, or suffix...',
    hint: 'Substring search over message text, service names and server names (matches any part or suffix of a word).',
  },
  {
    value: SEARCH_IN.TRANSACTION,
    label: 'Transaction ID',
    placeholder: 'Transaction or IPS message ID...',
    hint: 'Matches transaction IDs and IPS message IDs containing what you type (prefix, middle, or suffix).',
  },
  {
    value: SEARCH_IN.CUSTOMER,
    label: 'Account or phone',
    placeholder: 'Account, phone, or suffix...',
    hint: 'Matches customer account, creditor account, or phone number (full, partial, or suffix). Results stay masked.',
  },
];

/** FR-3.2: the backend keeps only lines with a transaction ID and a verified Nib 7000-series customer account. */
export const BUSINESS_ONLY_HINT =
  'Business transactions only: lines with a transaction ID and a verified Nib 7000-series customer account (12 digits starting with 7000).';

export const searchInOption = (value) => SEARCH_IN_OPTIONS.find((o) => o.value === value) || SEARCH_IN_OPTIONS[0];

export function formatLogTime(timestamp) {
  return timestamp ? String(timestamp).replace('T', ' ').substring(0, 23) : '—';
}

export function hasMaskedPii(log) {
  return Boolean(log?.accountNumber || log?.creditorAccount || log?.phoneNumber);
}

/** "1,234" or, when the backend capped the count, "10,000+". */
export function formatTotal(totalItems, totalCapped = false) {
  const n = (Number(totalItems) || 0).toLocaleString();
  return totalCapped ? `${n}+` : n;
}
