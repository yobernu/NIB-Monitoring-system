import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Archive,
  ArrowLeftRight,
  BellRing,
  Eye,
  EyeOff,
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
  EmptyState,
  ErrorState,
  Field,
  IconButton,
  Input,
  PageHeader,
  SegmentedControl,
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

/**
 * The three ways to look at the page.
 *
 * COMMON is where it opens: the parameters operations actually revisits, marked as such in the backend
 * catalogue, so a page of 38 is a page of a dozen on an ordinary day. ALL is everything that is not hidden —
 * the commissioning values are there, one click away, never behind a search. HIDDEN is what this administrator
 * put away, and the only place it can be brought back from.
 */
export const VIEWS = Object.freeze({ COMMON: 'COMMON', ALL: 'ALL', HIDDEN: 'HIDDEN' });

/** What each view is, in one line under the selector. */
const VIEW_HINT = Object.freeze({
  COMMON: 'The parameters operations comes back to. The rest were chosen when the monitor was commissioned — '
    + 'they are under All, not behind a search.',
  ALL: 'Every parameter you have not hidden. Hide one with the eye beside it: it goes on working exactly as it is.',
  HIDDEN: 'Parameters you have put away. This is your own page — no colleague lost these controls — and showing '
    + 'one again is the only way to edit it.',
});

/** Whether a setting belongs in a view. Hidden always wins: nothing hidden appears under Common or All. */
export function inView(setting, view) {
  if (view === VIEWS.HIDDEN) return !!setting.hidden;
  if (setting.hidden) return false;
  return view === VIEWS.ALL || !!setting.common;
}

/** The keys this administrator has hidden, as the API wants them back: the complete set. */
export function hiddenKeysOf(groups) {
  return settingsOf(groups).filter((s) => s.hidden).map((s) => s.key);
}

/** Groups holding only the settings that belong in this view; a group with none is dropped. */
export function groupsForView(groups, view) {
  return (groups || [])
    .map((group) => ({ ...group, settings: (group.settings || []).filter((s) => inView(s, view)) }))
    .filter((group) => group.settings.length > 0);
}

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

/**
 * Keys whose value differs from what the server last sent.
 *
 * A hidden setting is never one of them. It cannot be edited while it is hidden, and hiding one puts its value
 * back to the stored one, so counting it here could only mean saving a change nobody can see on the page.
 */
export function changedKeys(groups, values) {
  return settingsOf(groups)
    .filter((s) => !s.hidden)
    .filter((s) => (values[s.key] ?? '').trim() !== (s.value ?? '').trim())
    .map((s) => s.key);
}

const when = (v) => (v ? String(v).replace('T', ' ').slice(0, 16) : null);

/** The sentence under a field: what it does, what it shipped as, and who last touched it. */
function hintFor(setting) {
  const lastChange = when(setting.updatedAt);
  return [
    setting.description,
    `Default ${setting.defaultValue}${setting.unit ? ` ${setting.unit}` : ''}.`,
    lastChange && setting.updatedBy && setting.updatedBy !== 'SYSTEM'
      ? `Changed by ${setting.updatedBy} on ${lastChange}.`
      : null,
  ].filter(Boolean).join(' ');
}

/** Puts one parameter away. Off this administrator's page only, and reversible from the Hidden view. */
function HideButton({ setting, onHide, disabled }) {
  return (
    <IconButton
      icon={EyeOff}
      size="sm"
      label={`Hide ${setting.label}`}
      disabled={disabled}
      className="shrink-0 text-subtle hover:text-fg"
      onClick={() => onHide(setting)}
    />
  );
}

function SettingRow({ setting, value, error, warning, onChange, onHide, hiding }) {
  const changed = (value ?? '').trim() !== (setting.value ?? '').trim();
  const hint = hintFor(setting);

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
        <div className="flex items-center gap-1 shrink-0">
          <Switch
            checked={value === 'true'}
            onChange={(next) => onChange(setting.key, next ? 'true' : 'false')}
            label={value === 'true' ? 'On' : 'Off'}
          />
          {onHide && <HideButton setting={setting} onHide={onHide} disabled={hiding} />}
        </div>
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
          {onHide && <HideButton setting={setting} onHide={onHide} disabled={hiding} />}
        </div>
        {warning && !error && <p className="text-xs text-warning mt-1">{warning}</p>}
        </>
      )}
    </Field>
  );
}

/**
 * One parameter in the Hidden view: what it is, what it is set to, and the way back.
 *
 * It is deliberately not editable here. Hiding something is saying "not mine to worry about"; the page takes
 * that at face value and asks for it to be shown again before it can be changed, so a value can never be
 * altered from a list an administrator is only skimming to tidy up.
 */
function HiddenRow({ setting, onShow, busy }) {
  return (
    <div className="flex items-start justify-between gap-4 py-3 border-b border-line last:border-0">
      <div className="min-w-0">
        <p className="text-sm font-medium text-fg">{setting.label}</p>
        <p className="text-xs text-muted mt-0.5">
          {setting.description} Currently <span className="font-medium text-fg">{setting.value}</span>
          {setting.unit ? ` ${setting.unit}` : ''}.
        </p>
      </div>
      <Button variant="secondary" size="sm" icon={Eye} className="shrink-0" disabled={busy} onClick={() => onShow(setting)}>
        Show
      </Button>
    </div>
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
  const [view, setView] = useState(VIEWS.COMMON);
  const [hidingBusy, setHidingBusy] = useState(false);

  const apply = useCallback((data) => {
    const next = data?.groups || [];
    setGroups(next);
    setContext(data?.context || {});
    setValues(valuesOf(next));
  }, []);

  /**
   * Takes a fresh catalogue from the server without throwing away what is being typed.
   *
   * Hiding a parameter is a round trip that answers with the whole page, so the plain {@link apply} would reset
   * every field to its stored value and quietly lose an edit in a group the administrator was not even looking
   * at. Edits are kept; the keys in {@code revert} — the one just hidden — deliberately go back to the stored
   * value, because a change nobody can see on the page must not be waiting in the next save.
   */
  const applyKeepingEdits = useCallback((data, revert = []) => {
    const next = data?.groups || [];
    setGroups(next);
    setContext(data?.context || {});
    setValues((current) => {
      const stored = valuesOf(next);
      const merged = { ...stored };
      for (const key of Object.keys(stored)) {
        if (key in current && !revert.includes(key)) merged[key] = current[key];
      }
      return merged;
    });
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

  // Only what can be seen can be wrong: a hidden parameter holds its stored value, which the server already
  // accepted, so letting one block the Save button would be an error with nothing on screen to correct.
  const errors = useMemo(() => {
    const found = {};
    for (const setting of settingsOf(groups)) {
      if (setting.hidden) continue;
      const problem = validate(setting, values[setting.key]);
      if (problem) found[setting.key] = problem;
    }
    return found;
  }, [groups, values]);

  const hiddenKeys = useMemo(() => hiddenKeysOf(groups), [groups]);
  const counts = useMemo(() => {
    const all = settingsOf(groups);
    return {
      [VIEWS.COMMON]: all.filter((s) => inView(s, VIEWS.COMMON)).length,
      [VIEWS.ALL]: all.filter((s) => inView(s, VIEWS.ALL)).length,
      [VIEWS.HIDDEN]: all.filter((s) => s.hidden).length,
    };
  }, [groups]);
  const shownGroups = useMemo(() => groupsForView(groups, view), [groups, view]);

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

  /**
   * Stores the complete hidden set for this administrator. The server answers with the page as it now stands,
   * so one round trip both saves the preference and refreshes what is on screen.
   */
  const saveHidden = async (keys, { revert = [], success, failure }) => {
    setHidingBusy(true);
    try {
      const res = await settingsApi.updateHidden(keys);
      applyKeepingEdits(res?.data, revert);
      if (success) toast.success(success);
    } catch (err) {
      toast.error(getErrorMessage(err, failure));
    } finally {
      setHidingBusy(false);
    }
  };

  const hide = (setting) => {
    const losingAnEdit = changed.includes(setting.key);
    return saveHidden([...hiddenKeys, setting.key], {
      revert: [setting.key],
      success: losingAnEdit
        ? `${setting.label} is hidden, and its unsaved change was dropped. It is under Hidden, still set to ${setting.value}.`
        : `${setting.label} is hidden. It keeps working as it is; bring it back under Hidden.`,
      failure: `${setting.label} could not be hidden.`,
    });
  };

  const show = (setting) => saveHidden(hiddenKeys.filter((key) => key !== setting.key), {
    success: `${setting.label} is back on your settings page.`,
    failure: `${setting.label} could not be shown again.`,
  });

  const showEverything = async () => {
    await saveHidden([], {
      success: 'Every parameter is on your settings page again.',
      failure: 'The hidden parameters could not be shown again.',
    });
    setView(VIEWS.ALL);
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
        description="How this monitor behaves: alert thresholds, ingestion and watcher limits, log query bounds, sign-in lockout and the retention policy. A saved change applies immediately and is recorded in the security audit log. The page opens on the parameters operations revisits; All has every one of them, and anything you hide is hidden from your page alone. Database credentials, encryption keys and folder locations stay in the deployment configuration."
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

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <SegmentedControl
            label="Which settings to show"
            value={view}
            onChange={setView}
            options={[
              { value: VIEWS.COMMON, label: `Common (${counts[VIEWS.COMMON]})` },
              { value: VIEWS.ALL, label: `All (${counts[VIEWS.ALL]})` },
              { value: VIEWS.HIDDEN, label: `Hidden (${counts[VIEWS.HIDDEN]})` },
            ]}
          />
          {view === VIEWS.HIDDEN && counts[VIEWS.HIDDEN] > 0 && (
            <Button variant="secondary" size="sm" icon={Eye} disabled={hidingBusy} onClick={showEverything}>
              Show all
            </Button>
          )}
        </div>
        <p className="text-xs text-muted max-w-xl">{VIEW_HINT[view]}</p>
      </div>

      <form id="settings-form" onSubmit={submit} className="space-y-6">
        {shownGroups.map((group) => (
          <Card key={group.id}>
            <CardHeader title={group.label} description={group.description} icon={GROUP_ICONS[group.id] || SlidersHorizontal} />
            {view === VIEWS.HIDDEN ? (
              <div>
                {group.settings.map((setting) => (
                  <HiddenRow key={setting.key} setting={setting} onShow={show} busy={hidingBusy} />
                ))}
              </div>
            ) : (
              <div className="grid gap-x-6 gap-y-4 md:grid-cols-2">
                {group.settings.map((setting) => (
                  <SettingRow
                    key={setting.key}
                    setting={setting}
                    value={values[setting.key]}
                    error={errors[setting.key]}
                    warning={warnings[setting.key]}
                    onChange={update}
                    onHide={hide}
                    hiding={hidingBusy}
                  />
                ))}
              </div>
            )}
          </Card>
        ))}

        {!shownGroups.length && (
          <Card>
            {view === VIEWS.HIDDEN ? (
              <EmptyState
                icon={EyeOff}
                title="Nothing is hidden"
                description="Your settings page shows every parameter. Hide one with the eye beside it and it waits here until you want it back."
              />
            ) : counts[VIEWS.HIDDEN] > 0 ? (
              <EmptyState
                icon={Eye}
                title={view === VIEWS.COMMON ? 'You have hidden the everyday parameters' : 'Every parameter is hidden'}
                description="They are all still set and the monitor is still running on them — they are only off this page."
                action={<Button variant="secondary" icon={Eye} disabled={hidingBusy} onClick={showEverything}>Show all</Button>}
              />
            ) : (
              <EmptyState
                icon={SlidersHorizontal}
                title={view === VIEWS.COMMON ? 'Nothing is marked as everyday' : 'No parameters to show'}
                description={view === VIEWS.COMMON
                  ? 'This release marks none of these parameters as one operations revisits. All has every one of them.'
                  : 'The catalogue came back empty, which should not happen. Reload the page, and report it if it persists.'}
                action={view === VIEWS.COMMON
                  ? <Button variant="secondary" onClick={() => setView(VIEWS.ALL)}>Show all settings</Button>
                  : null}
              />
            )}
          </Card>
        )}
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
