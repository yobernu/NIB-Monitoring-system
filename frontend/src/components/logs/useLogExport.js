import { useCallback, useRef, useState } from 'react';
import { logsApi, getErrorMessage } from '../../api/client';
import { toLogParams } from '../../hooks/useLogQuery';

/** Server-side cap for one export (nib.export.max-rows); the API flags truncation with X-Export-Truncated. */
export const CSV_EXPORT_MAX_ROWS = 10000;
export const CSV_EXPORT_FILENAME = 'nib_monitor_logs.csv';

/** Reads the X-Export-Truncated response header (axios lower-cases header names). */
function isTruncated(res) {
  const headers = res?.headers;
  const value = typeof headers?.get === 'function' ? headers.get('x-export-truncated') : headers?.['x-export-truncated'];
  return String(value ?? '').toLowerCase() === 'true';
}

function readBlobText(blob) {
  if (typeof blob.text === 'function') return blob.text();
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result ?? ''));
    reader.onerror = () => reject(reader.error);
    reader.readAsText(blob);
  });
}

/** Error bodies of blob requests arrive as a Blob; decode the standard JSON error before formatting it. */
async function exportErrorMessage(err) {
  const data = err?.response?.data;
  if (data instanceof Blob) {
    try {
      const parsed = JSON.parse(await readBlobText(data));
      return getErrorMessage({ ...err, response: { ...err.response, data: parsed } });
    } catch {
      return getErrorMessage({ ...err, response: { ...err.response, data: null } });
    }
  }
  return getErrorMessage(err);
}

function downloadBlob(blob, filename) {
  const url = URL.createObjectURL(blob);
  try {
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    anchor.rel = 'noopener';
    document.body.appendChild(anchor);
    anchor.click();
    document.body.removeChild(anchor);
  } finally {
    URL.revokeObjectURL(url);
  }
}

/**
 * Masked CSV export of exactly the filters on screen (the backend builds the file: masked PII, formula escaping,
 * BOM). Guards against double submission while a download is being prepared.
 */
export function useLogExport(filters, toast) {
  const [exporting, setExporting] = useState(false);
  const running = useRef(false);

  const exportCsv = useCallback(async () => {
    if (running.current) return;
    running.current = true;
    setExporting(true);
    try {
      const params = toLogParams(filters || {}, 0);
      delete params.page;
      delete params.size;
      const res = await logsApi.exportCsv(params);
      const blob = res?.data instanceof Blob ? res.data : new Blob([res?.data ?? ''], { type: 'text/csv;charset=utf-8' });
      downloadBlob(blob, CSV_EXPORT_FILENAME);
      if (isTruncated(res)) {
        toast.info(`Export capped at ${CSV_EXPORT_MAX_ROWS.toLocaleString()} rows — narrow the filters to export the rest.`);
      } else {
        toast.success(`Exported masked logs to ${CSV_EXPORT_FILENAME}.`);
      }
    } catch (err) {
      toast.error('CSV export failed: ' + (await exportErrorMessage(err)));
    } finally {
      running.current = false;
      setExporting(false);
    }
  }, [filters, toast]);

  return { exporting, exportCsv };
}
