import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Archive,
  ArrowLeftRight,
  BellRing,
  FolderInput,
  FolderSearch,
  Mail,
  RotateCcw,
  Save,
  AlertTriangle,
  ScrollText,
  ShieldCheck,
  SlidersHorizontal,
} from 'lucide-react';

import Modal from '../components/Modal';
import { getErrorMessage, settingsApi } from '../api/client';
import { useToast } from '../components/Toast';
import {
  Button,
  Card,
  CardHeader,
  ErrorState,
  Field,
  Input,
  PageHeader,
  Skeleton,
  Switch,
} from '../components/ui';

/** Icon per settings group id (backend SettingGroup). */
const GROUP_ICONS = Object.freeze({
  ALERT_RULES: BellRing,
  ALERT_EMAIL: Mail,
  TRANSACTIONS: ArrowLeftRight,
  INGESTION: FolderInput,
  WATCHER: FolderSearch,
  LOGS: ScrollText,
  SECURITY: ShieldCheck,
  RETENTION: Archive,
});

const NUMERIC = new Set(['INTEGER', 'LONG']);

const settingsOf = (groups) => (groups || []).flatMap((g) => g.settings || []);

/** Current value of every setting, keyed by setting key — the form's state. */
export function valuesOf(groups) {
  return Object.fromEntries(settingsOf(groups).map((s) => [s.key, s.value]));
}

/**
 * Why a value cannot be saved, or null when it is acceptable. Mirrors the backend's validation so an
 * administrator sees the problem while typing instead of after submitting.
 */
export function validate(setting, raw) {
  const value = (raw ?? '').trim();
  if (!value && setting.type !== 'TEXT') return 'A value is required.';
  if (NUMERIC.has(setting.type)) {
    if (!/^-?\d+$/.test(value)) return 'Enter a whole number.';
    const n = Number(value);
    const unit = setting.unit ? ` ${setting.unit}` : '';
    if (setting.min != null && n < setting.min) return `Must be at least ${setting.min}${unit}.`;
    if (setting.max != null && n > setting.max) return `Must not be more than ${setting.max}${unit}.`;
  }
  if (setting.type === 'EMAIL' && !/^[^\s@,]+@[^\s@,]+\.[A-Za-z]{2,}$/.test(value)) {
    return 'Enter an e-mail address.';
  }
  if (setting.type === 'EMAIL_LIST') {
    const bad = value.split(',').map((p) => p.trim()).filter((p) => !/^[^\s@,]+@[^\s@,]+\.[A-Za-z]{2,}$/.test(p));
    if (bad.length) return 'Enter one or more e-mail addresses separated by commas.';
  }
  if (setting.type === 'CRON' && value.split(/\s+/).length !== 6) {
    return 'Enter a cron expression with six fields, e.g. 0 30 2 * * *.';
  }
  return null;
}

const KEYS = Object.freeze({
  minFreeBytes: 'ingestion.min-free-bytes',
  attemptsPerUser: 'security.login.max-attempts-per-user',
  attemptsPerIp: 'security.login.max-attempts-per-ip',
  lockMinutes: 'security.login.lock-minutes',
  retentionEnabled: 'retention.enabled',
});

const RETENTION_PERIODS = Object.freeze({
  'retention.logs-days': 'log entries',
  'retention.traces-days': 'transactions',
  'retention.alerts-days': 'acknowledged alerts',
  'retention.archive-days': 'archived delivery files',
});

/** "12.4 GB" — enough precision to compare against a free-space figure. */
export function formatBytes(bytes) {
  if (bytes == null || Number.isNaN(Number(bytes))) return null;
  const units = ['bytes', 'KB', 'MB', 'GB', 'TB'];
  let value = Number(bytes);
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit += 1;
  }
  return `${unit === 0 ? value : value.toFixed(1)} ${units[unit]}`;
}

/**
 * Consequences an administrator cannot see from the field itself, keyed by setting. These are not validation
 * errors — every one of these values is inside its allowed range — but each one bites somewhere else: the
 * health endpoint the bank's monitoring system watches, colleagues who share a network address, or data that
 * the next purge deletes for good.
 *
 * @returns {{key: string, message: string}[]}
 */
export function risksOf(groups, values, context = {}) {
  const risks = [];
  const settings = settingsOf(groups);
  const current = (key) => settings.find((s) => s.key === key);
  const number = (key) => Number((values[key] ?? current(key)?.value ?? '').trim());
  const changedFrom = (key) => {
    const setting = current(key);
    return setting && (values[key] ?? '').trim() !== (setting.value ?? '').trim();
  };

  const free = context?.diskFreeBytes;
  if (changedFrom(KEYS.minFreeBytes) && free != null && number(KEYS.minFreeBytes) >= free) {
    risks.push({
      key: KEYS.minFreeBytes,
      message: `Only ${formatBytes(free)} is free on the smallest disk the monitor can see. A floor at or above that `
        + 'marks ingestion unhealthy as soon as you save, and /actuator/health reports DOWN to the bank\'s '
        + 'monitoring system.',
    });
  }

  if (changedFrom(KEYS.attemptsPerUser) && number(KEYS.attemptsPerUser) <= 2) {
    risks.push({
      key: KEYS.attemptsPerUser,
      message: `${number(KEYS.attemptsPerUser)} failed attempt${number(KEYS.attemptsPerUser) === 1 ? '' : 's'} will `
        + `lock a colleague out for ${number(KEYS.lockMinutes)} minutes, including after a single mistyped password. `
        + 'An administrator can release it from Staff without changing the password.',
    });
  }

  if (changedFrom(KEYS.attemptsPerIp) && number(KEYS.attemptsPerIp) < 10) {
    risks.push({
      key: KEYS.attemptsPerIp,
      message: 'Staff who reach the monitor through one address — a branch behind a single gateway — share this '
        + 'budget. While an address is throttled nobody on it can sign in, administrators included, so clearing it '
        + 'needs someone already signed in.',
    });
  }

  const retentionOn = (values[KEYS.retentionEnabled] ?? current(KEYS.retentionEnabled)?.value) === 'true';
  for (const [key, what] of Object.entries(RETENTION_PERIODS)) {
    const setting = current(key);
    if (!retentionOn || !setting || !changedFrom(key)) continue;
    if (number(key) < Number(setting.value)) {
      risks.push({
        key,
        message: `The next purge deletes ${what} older than ${number(key)} days, permanently. Only the nightly `
          + 'backup can bring them back.',
      });
    }
  }

  return risks;
}

/** Keys whose value differs from what the server last sent. */
export function changedKeys(groups, values) {
  return settingsOf(groups)
    .filter((s) => (values[s.key] ?? '').trim() !== (s.value ?? '').trim())
    .map((s) => s.key);
}

const when = (v) => (v ? String(v).replace('T', ' ').slice(0, 16) : null);

function SettingRow({ setting, value, error, warning, onChange }) {
  const changed = (value ?? '').trim() !== (setting.value ?? '').trim();
  const lastChange = when(setting.updatedAt);
  const hint = [
    setting.description,
    `Default ${setting.defaultValue}${setting.unit ? ` ${setting.unit}` : ''}.`,
    lastChange && setting.updatedBy && setting.updatedBy !== 'SYSTEM'
      ? `Changed by ${setting.updatedBy} on ${lastChange}.`
      : null,
  ].filter(Boolean).join(' ');

  if (setting.type === 'BOOLEAN') {
    return (
      <div className="flex items-start justify-between gap-4 py-3">
        <div className="min-w-0">
          <p className="text-sm font-medium text-fg">
            {setting.label}
            {changed && <span className="ml-2 text-xs font-normal text-warning">unsaved</span>}
          </p>
          <p className="text-xs text-muted mt-0.5">{hint}</p>
          {warning && <p className="text-xs text-warning mt-1">{warning}</p>}
        </div>
        <Switch
          checked={value === 'true'}
          onChange={(next) => onChange(setting.key, next ? 'true' : 'false')}
          label={value === 'true' ? 'On' : 'Off'}
          className="shrink-0"
        />
      </div>
    );
  }

  return (
    <Field
      label={changed ? `${setting.label} (unsaved)` : setting.label}
      hint={hint}
      error={error}
    >
      {(id) => (
        <>
        <div className="flex items-center gap-2">
          <Input
            id={id}
            value={value ?? ''}
            inputMode={NUMERIC.has(setting.type) ? 'numeric' : undefined}
            spellCheck={false}
            aria-invalid={error ? 'true' : undefined}
            className={setting.type === 'CRON' ? 'font-mono' : undefined}
            onChange={(e) => onChange(setting.key, e.target.value)}
          />
          {setting.unit && <span className="text-xs text-muted whitespace-nowrap">{setting.unit}</span>}
        </div>
        {warning && !error && <p className="text-xs text-warning mt-1">{warning}</p>}
        </>
      )}
    </Field>
  );
}

/** Save needs a deliberate second step when a change reaches past this page. */
function ConfirmRisksDialog({ risks, labelOf, onClose, onConfirm, busy }) {
  return (
    <Modal
      title="Save these changes?"
      description="These values are allowed, but they have a consequence outside this page."
      onClose={busy ? undefined : onClose}
      dismissible={!busy}
      icon={<span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-warning-soft text-warning"><AlertTriangle className="w-4 h-4" aria-hidden="true" /></span>}
      footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={busy}>Go back</Button>
          <Button onClick={onConfirm} loading={busy}>Save anyway</Button>
        </div>
      }
    >
      <ul className="space-y-3">
        {risks.map((risk) => (
          <li key={risk.key} className="text-sm">
            <p className="font-medium text-fg">{labelOf(risk.key)}</p>
            <p className="text-muted mt-0.5">{risk.message}</p>
          </li>
        ))}
      </ul>
    </Modal>
  );
}

function ConfirmResetDialog({ onClose, onConfirm, busy }) {
  return (
    <Modal
      title="Restore the shipped defaults"
      description="Every parameter on this page goes back to the value it shipped with."
      onClose={busy ? undefined : onClose}
      dismissible={!busy}
      icon={<span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-warning-soft text-warning"><RotateCcw className="w-4 h-4" aria-hidden="true" /></span>}
      footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={busy}>Cancel</Button>
          <Button variant="danger" onClick={onConfirm} loading={busy}>Restore defaults</Button>
        </div>
      }
    >
      <p className="text-sm text-muted">
        Alert thresholds, ingestion and watcher limits, log query bounds, the sign-in lockout, the session length and
        the retention policy are all affected. Data retention goes back to off, so nothing is deleted until it is
        switched on again.
      </p>
    </Modal>
  );
}

/**
 * /settings — the run-time configuration of the monitor (ROLE_ADMIN).
 *
 * These parameters used to be fixed in application.yml and needed a restart; they now live in the database and a
 * saved change applies to the next rule evaluation, request or ingestion chunk. Secrets and host identity
 * (credentials, keys, directories, ports) stay in the deployment configuration and are deliberately not here.
 */
export default function SettingsPage() {
  const toast = useToast();
  const [groups, setGroups] = useState(null);
  const [context, setContext] = useState({});
  const [values, setValues] = useState({});
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [saving, setSaving] = useState(false);
  const [resetting, setResetting] = useState(false);
  const [confirmingReset, setConfirmingReset] = useState(false);
  const [confirmingRisks, setConfirmingRisks] = useState(false);

  const apply = useCallback((data) => {
    const next = data?.groups || [];
    setGroups(next);
    setContext(data?.context || {});
    setValues(valuesOf(next));
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await settingsApi.getSettings();
      apply(res?.data);
      setError(null);
    } catch (err) {
      setError(getErrorMessage(err, 'The settings could not be loaded.'));
    } finally {
      setLoading(false);
    }
  }, [apply]);

  useEffect(() => {
    load();
  }, [load]);

  const errors = useMemo(() => {
    const found = {};
    for (const setting of settingsOf(groups)) {
      const problem = validate(setting, values[setting.key]);
      if (problem) found[setting.key] = problem;
    }
    return found;
  }, [groups, values]);

  const changed = useMemo(() => changedKeys(groups, values), [groups, values]);
  const invalidCount = Object.keys(errors).length;

  const risks = useMemo(() => risksOf(groups, values, context), [groups, values, context]);
  const warnings = useMemo(
    () => Object.fromEntries(risks.map((risk) => [risk.key, risk.message])),
    [risks],
  );
  const labelOf = useCallback(
    (key) => settingsOf(groups).find((s) => s.key === key)?.label || key,
    [groups],
  );

  const update = (key, value) => setValues((current) => ({ ...current, [key]: value }));

  const submit = (event) => {
    event?.preventDefault();
    if (!changed.length || invalidCount) return;
    if (risks.length) {
      setConfirmingRisks(true);
      return;
    }
    save();
  };

  const save = async () => {
    if (!changed.length || invalidCount) return;
    setSaving(true);
    try {
      const submitted = Object.fromEntries(changed.map((key) => [key, values[key]]));
      const res = await settingsApi.updateSettings(submitted);
      apply(res?.data);
      const count = res?.data?.changed?.length ?? changed.length;
      toast.success(`${count} setting${count === 1 ? '' : 's'} saved. The change applies from now on — no restart needed.`);
    } catch (err) {
      toast.error(getErrorMessage(err, 'The settings could not be saved.'));
    } finally {
      setSaving(false);
      setConfirmingRisks(false);
    }
  };

  const restoreDefaults = async () => {
    setResetting(true);
    try {
      const res = await settingsApi.resetSettings();
      apply(res?.data);
      toast.success('Every parameter is back to its shipped default.');
      setConfirmingReset(false);
    } catch (err) {
      toast.error(getErrorMessage(err, 'The defaults could not be restored.'));
    } finally {
      setResetting(false);
    }
  };

  if (!groups) {
    return (
      <div className="space-y-6">
        <PageHeader title="Settings" />
        {error ? (
          <Card><ErrorState title="Settings unavailable" message={error} onRetry={load} retrying={loading} /></Card>
        ) : (
          <div role="status" aria-label="Loading settings" className="space-y-4">
            {[0, 1, 2].map((i) => <Skeleton key={i} className="h-40 rounded-2xl" />)}
          </div>
        )}
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title="Settings"
        description="How this monitor behaves: alert thresholds, ingestion and watcher limits, log query bounds, sign-in lockout and the retention policy. A saved change applies immediately and is recorded in the security audit log. Database credentials, encryption keys and folder locations stay in the deployment configuration."
        actions={
          <>
            <Button variant="secondary" icon={RotateCcw} onClick={() => setConfirmingReset(true)} disabled={saving || resetting}>
              Restore defaults
            </Button>
            <Button
              type="submit"
              form="settings-form"
              icon={Save}
              loading={saving}
              disabled={!changed.length || invalidCount > 0}
              title={invalidCount ? 'Correct the highlighted values first' : undefined}
            >
              Save changes
            </Button>
          </>
        }
      />

      {(changed.length > 0 || invalidCount > 0) && (
        <Card
          role="status"
          className={invalidCount ? 'border-danger/30 bg-danger-soft text-sm text-danger' : 'border-warning/30 bg-warning-soft text-sm text-warning'}
        >
          {invalidCount
            ? `${invalidCount} value${invalidCount === 1 ? ' needs' : 's need'} correcting before these settings can be saved.`
            : `${changed.length} unsaved change${changed.length === 1 ? '' : 's'}. Nothing takes effect until you save.`}
        </Card>
      )}

      <form id="settings-form" onSubmit={submit} className="space-y-6">
        {groups.map((group) => (
          <Card key={group.id}>
            <CardHeader title={group.label} description={group.description} icon={GROUP_ICONS[group.id] || SlidersHorizontal} />
            <div className="grid gap-x-6 gap-y-4 md:grid-cols-2">
              {group.settings.map((setting) => (
                <SettingRow
                  key={setting.key}
                  setting={setting}
                  value={values[setting.key]}
                  error={errors[setting.key]}
                  warning={warnings[setting.key]}
                  onChange={update}
                />
              ))}
            </div>
          </Card>
        ))}
      </form>

      {confirmingRisks && (
        <ConfirmRisksDialog
          risks={risks}
          labelOf={labelOf}
          busy={saving}
          onClose={() => setConfirmingRisks(false)}
          onConfirm={save}
        />
      )}

      {confirmingReset && (
        <ConfirmResetDialog
          busy={resetting}
          onClose={() => setConfirmingReset(false)}
          onConfirm={restoreDefaults}
        />
      )}
    </div>
  );
}
