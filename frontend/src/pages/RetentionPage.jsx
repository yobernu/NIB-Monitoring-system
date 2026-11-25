import React, { useCallback, useEffect, useState } from 'react';
import { Archive, CalendarClock, Database, FileArchive, ShieldCheck, Trash2 } from 'lucide-react';
import Modal from '../components/Modal';
import { adminApi, getErrorMessage } from '../api/client';
import { useToast } from '../components/Toast';
import { useTelemetry } from '../state/TelemetryProvider';
import { Badge, Button, Card, CardHeader, ErrorState, Field, Input, PageHeader, Skeleton, StatCard } from '../components/ui';

export const CONFIRM_WORD = 'PURGE';

const when = (v) => (v ? String(v).replace('T', ' ').slice(0, 19) : '—');
const count = (v) => (Number(v) || 0).toLocaleString();

/** Day before which data is removed, as YYYY-MM-DD (shown so the administrator sees what a purge means). */
export function cutoffDate(days, now = new Date()) {
  const d = new Date(now.getTime() - Number(days) * 86_400_000);
  return d.toISOString().slice(0, 10);
}

function ConfirmPurgeDialog({ policy, onClose, onDone }) {
  const toast = useToast();
  const [typed, setTyped] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  const run = async (e) => {
    e.preventDefault();
    if (typed !== CONFIRM_WORD) return;
    setBusy(true);
    setError(null);
    try {
      const res = await adminApi.runRetention();
      toast.success(`Purge finished: ${count(res?.data?.logsDeleted)} log entries and ${count(res?.data?.filesDeleted)} archived files removed.`);
      onDone(res?.data);
      onClose();
    } catch (err) {
      setError(getErrorMessage(err, 'The purge could not be run.'));
      setBusy(false);
    }
  };

  return (
    <Modal
      title="Run data purge now"
      description="Deleted data cannot be restored."
      onClose={busy ? undefined : onClose}
      dismissible={!busy}
      icon={<span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-danger-soft text-danger"><Trash2 className="w-4 h-4" aria-hidden="true" /></span>}
      footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={busy}>Cancel</Button>
          <Button type="submit" form="purge-form" variant="danger" loading={busy} disabled={typed !== CONFIRM_WORD}>Purge</Button>
        </div>
      }
    >
      <form id="purge-form" onSubmit={run} className="space-y-4 text-sm">
        <ul className="list-disc space-y-1 pl-5 text-muted">
          <li>Log entries dated before <span className="font-mono text-fg">{cutoffDate(policy.logsDays)}</span></li>
          <li>Transactions started before <span className="font-mono text-fg">{cutoffDate(policy.tracesDays)}</span>, with their hops</li>
          <li>Acknowledged, not escalated alerts raised before <span className="font-mono text-fg">{cutoffDate(policy.alertsDays)}</span></li>
          <li>Archived delivered files finished before <span className="font-mono text-fg">{cutoffDate(policy.archiveDays)}</span> (never failed/)</li>
        </ul>
        <Field label={`Type ${CONFIRM_WORD} to confirm`}>
          {(id) => <Input id={id} value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" spellCheck={false} className="font-mono" />}
        </Field>
        {error && <p role="alert" className="text-danger">{error}</p>}
      </form>
    </Modal>
  );
}

/** /retention — data-retention policy, last purge and an audited on-demand purge (ROLE_ADMIN). */
export default function RetentionPage() {
  const { refreshAll } = useTelemetry() || {};
  const [policy, setPolicy] = useState(null);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(true);
  const [confirming, setConfirming] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await adminApi.getRetention();
      setPolicy(res?.data || null);
      setError(null);
    } catch (err) {
      setError(getErrorMessage(err, 'The retention policy could not be loaded.'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  if (!policy) {
    return (
      <div className="space-y-6">
        <PageHeader title="Data retention" />
        {error ? (
          <Card><ErrorState title="Retention policy unavailable" message={error} onRetry={load} retrying={loading} /></Card>
        ) : (
          <div role="status" aria-label="Loading retention policy" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            {[0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-28 rounded-2xl" />)}
          </div>
        )}
      </div>
    );
  }

  const last = policy.lastRun;
  const neverPurged = [...(policy.neverPurged || []), ...(policy.archivesNeverPurged || [])];

  return (
    <div className="space-y-6">
      <PageHeader
        title="Data retention"
        description="How long monitoring data is kept. Purges run automatically on the schedule below; every purge is recorded in the security audit log."
        actions={
          <Button variant="danger" icon={Trash2} onClick={() => setConfirming(true)} disabled={!policy.enabled}
            title={policy.enabled ? undefined : 'Retention is disabled on this deployment'}>
            Run purge now
          </Button>
        }
      />

      {!policy.enabled && (
        <Card role="status" className="border-warning/30 bg-warning-soft text-sm text-warning">
          Retention is disabled on this deployment (<span className="font-mono">nib.retention.enabled=false</span>): nothing is
          deleted automatically or on demand. Data is kept until an administrator enables the policy.
        </Card>
      )}

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard label="Log entries" icon={Database} value={`${policy.logsDays} days`} footnote={`Older than ${cutoffDate(policy.logsDays)}`} />
        <StatCard label="Transactions" icon={CalendarClock} value={`${policy.tracesDays} days`} footnote={`Started before ${cutoffDate(policy.tracesDays)}`} />
        <StatCard label="Acknowledged alerts" icon={Archive} value={`${policy.alertsDays} days`} footnote="Escalated alerts are kept" />
        <StatCard label="Archived deliveries" icon={FileArchive} value={policy.archiveDays ? `${policy.archiveDays} days` : '—'} footnote="processed/, rejected/, duplicates/" />
      </div>

      <div className="grid gap-6 lg:grid-cols-2">
        <Card>
          <CardHeader title="Last purge" icon={Trash2} description={last ? `${when(last.finishedAt)} · by ${last.triggeredBy}` : 'No purge has run since the service started.'} />
          {last && (
            <dl className="grid grid-cols-2 gap-3 text-sm">
              {[['Log entries', last.logsDeleted], ['Transactions', last.tracesDeleted], ['Hops', last.hopsDeleted],
                ['Alerts', last.alertsDeleted], ['Ingestion jobs', last.jobsDeleted], ['Archived files', last.filesDeleted]].map(([label, v]) => (
                <div key={label}>
                  <dt className="text-xs text-muted">{label}</dt>
                  <dd className="tabular font-medium text-fg">{count(v)}</dd>
                </div>
              ))}
            </dl>
          )}
        </Card>
        <Card>
          <CardHeader title="Never purged" icon={ShieldCheck} description={`Schedule: ${policy.schedule || '—'} (server time)`} />
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Data that is never purged">
            {neverPurged.map((t) => <Badge key={t} tone="success">{t}</Badge>)}
          </div>
        </Card>
      </div>

      {confirming && (
        <ConfirmPurgeDialog
          policy={policy}
          onClose={() => setConfirming(false)}
          onDone={() => {
            load();
            refreshAll?.();
          }}
        />
      )}
    </div>
  );
}
