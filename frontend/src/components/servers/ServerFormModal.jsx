import React, { useState } from 'react';
import { Server } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Input, Select, Switch, Textarea } from '../ui';
import { serversApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';

export const SERVER_NAME_PATTERN = /^[a-z0-9][a-z0-9-]{2,63}$/;
export const ENVIRONMENTS = ['PRODUCTION', 'DR', 'UAT', 'TEST'];
export const SERVER_TYPES = ['CHANNEL_API', 'ESB_MIDDLEWARE', 'CORE_BANKING', 'PAYMENT_GATEWAY', 'OTHER'];
export const LOG_FORMATS = ['PIPE_DELIMITED', 'XML_BRACKETED', 'STRUCTURED_TEXT', 'STANDARD'];

/** IPv4, IPv6 (loose) or an RFC 1123 hostname. The backend performs the authoritative check. */
const IPV4 = /^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$/;
const IPV6 = /^[0-9a-fA-F:]{2,39}$/;
const HOSTNAME = /^(?=.{1,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)(\.[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$/;
export const isValidAddress = (v) => IPV4.test(v) || (v.includes(':') && IPV6.test(v)) || (!/^[\d.]+$/.test(v) && HOSTNAME.test(v));

const label = (v) => v.replace(/_/g, ' ').toLowerCase().replace(/^\w/, (c) => c.toUpperCase());

/** What each format reads (STANDARD is the historical name of the T24 structured text format). */
export const LOG_FORMAT_LABELS = {
  PIPE_DELIMITED: 'Pipe-delimited (SuperApp, NLog)',
  XML_BRACKETED: 'Bracketed with XML / JSON payloads (WSO2, EthSwitch)',
  STRUCTURED_TEXT: 'Structured text (T24 core)',
  STANDARD: 'Structured text (T24 core, legacy name)',
};

export const MIN_LEVEL_OPTIONS = [
  { value: '', label: 'Keep every level' },
  { value: 'INFO', label: 'INFO and above (drop DEBUG, TRACE)' },
  { value: 'WARN', label: 'WARN and above' },
];

const GLOB = /^[a-z0-9._\-*?[\]]{1,64}$/;
const CHANNEL = /^[A-Z0-9_]{2,50}$/;
const ZONE = /^[A-Za-z]+(?:[/_+-][A-Za-z0-9_+-]+)*$|^UTC$|^GMT$/;
export const COMMON_ZONES = ['Africa/Addis_Ababa', 'UTC', 'Africa/Nairobi', 'Europe/London'];

/** Comma-separated globs as the backend stores them, or an error message. */
export function checkPatterns(raw) {
  const globs = raw.split(',').map((g) => g.trim().toLowerCase()).filter(Boolean);
  if (globs.length > 5) return 'At most 5 patterns.';
  const bad = globs.find((g) => !GLOB.test(g) || g.includes('**'));
  return bad ? `"${bad}": use letters, digits, '.', '_', '-', '*', '?' and [..] only (no folders).` : null;
}

const EMPTY = Object.freeze({
  name: '',
  displayName: '',
  ipAddress: '',
  environment: 'PRODUCTION',
  serverType: 'CHANNEL_API',
  logFormat: '',
  description: '',
  fileNamePatterns: '',
  timeZone: '',
  minLevel: '',
  expectedIntervalMinutes: '',
  pipelineOrder: '',
  terminalHop: false,
  channel: '',
});

const text = (v) => (v === null || v === undefined ? '' : String(v));

/**
 * Register (server = null) or edit a monitored node (ROLE_ADMIN). The node name is the identifier
 * referenced by every stored log line, so it is set once and read-only afterwards.
 */
export default function ServerFormModal({ server = null, onClose, onSaved }) {
  const toast = useToast();
  const isEdit = Boolean(server);
  const [form, setForm] = useState(() =>
    isEdit
      ? {
          ...EMPTY,
          name: server.name || '',
          displayName: server.displayName || '',
          ipAddress: server.ipAddress || '',
          environment: ENVIRONMENTS.includes(server.environment) ? server.environment : 'PRODUCTION',
          serverType: SERVER_TYPES.includes(server.serverType) ? server.serverType : 'OTHER',
          logFormat: LOG_FORMATS.includes(server.logFormat) ? server.logFormat : '',
          description: server.description || '',
          fileNamePatterns: text(server.fileNamePatterns),
          timeZone: text(server.timeZone),
          minLevel: text(server.minLevel),
          expectedIntervalMinutes: text(server.expectedIntervalMinutes),
          pipelineOrder: text(server.pipelineOrder),
          terminalHop: server.terminalHop === true,
          channel: text(server.channel),
        }
      : { ...EMPTY }
  );
  const [touched, setTouched] = useState({});
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(null);

  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value }));
  const touch = (key) => () => setTouched((t) => ({ ...t, [key]: true }));

  const name = form.name.trim();
  const address = form.ipAddress.trim();
  const errors = {
    name: !isEdit && !SERVER_NAME_PATTERN.test(name)
      ? 'Use 3–64 lower-case letters, digits or hyphens, starting with a letter or digit.'
      : null,
    displayName: !form.displayName.trim() ? 'Display name is required.' : form.displayName.length > 150 ? 'At most 150 characters.' : null,
    ipAddress: !address ? 'IP address or hostname is required.' : !isValidAddress(address) ? 'Enter a valid IPv4, IPv6 address or hostname.' : null,
    description: form.description.length > 255 ? 'At most 255 characters.' : null,
    logFormat: !form.logFormat ? 'Choose the format of this node\'s log files.' : null,
    fileNamePatterns: form.fileNamePatterns.trim() ? checkPatterns(form.fileNamePatterns) : null,
    timeZone: form.timeZone.trim() && !ZONE.test(form.timeZone.trim()) ? 'Use an IANA zone such as Africa/Addis_Ababa.' : null,
    expectedIntervalMinutes: form.expectedIntervalMinutes !== '' && !(Number.isInteger(Number(form.expectedIntervalMinutes))
      && Number(form.expectedIntervalMinutes) >= 1 && Number(form.expectedIntervalMinutes) <= 10080)
      ? 'Whole minutes between 1 and 10080 (one week).' : null,
    pipelineOrder: form.pipelineOrder !== '' && !(Number.isInteger(Number(form.pipelineOrder)) && Number(form.pipelineOrder) >= 1 && Number(form.pipelineOrder) <= 99)
      ? 'A number between 1 and 99.' : null,
    channel: form.channel.trim() && !CHANNEL.test(form.channel.trim()) ? '2–50 upper-case letters, digits or _ (e.g. SUPERAPP).' : null,
  };
  const valid = !Object.values(errors).some(Boolean);

  const submit = async (e) => {
    e.preventDefault();
    setTouched(Object.fromEntries(Object.keys(errors).map((k) => [k, true])));
    if (!valid || saving) return;
    setSaving(true);
    setError(null);
    const payload = {
      displayName: form.displayName.trim(),
      ipAddress: address,
      environment: form.environment,
      serverType: form.serverType,
      logFormat: form.logFormat,
      description: form.description.trim(),
      // Ingestion profile: the whole profile is sent (an empty field clears the setting)
      fileNamePatterns: form.fileNamePatterns.trim() || null,
      timeZone: form.timeZone.trim() || null,
      minLevel: form.minLevel || null,
      expectedIntervalMinutes: form.expectedIntervalMinutes === '' ? null : Number(form.expectedIntervalMinutes),
      pipelineOrder: form.pipelineOrder === '' ? null : Number(form.pipelineOrder),
      terminalHop: form.terminalHop,
      channel: form.channel.trim() || null,
    };
    try {
      if (isEdit) {
        await serversApi.updateServer(server.name, payload);
        toast.success(`Server ${server.name} updated.`);
      } else {
        await serversApi.createServer({ name, ...payload });
        toast.success(`Server ${name} registered.`);
      }
      onSaved?.();
      onClose?.();
    } catch (err) {
      setError(getErrorMessage(err));
    } finally {
      setSaving(false);
    }
  };

  const show = (key) => (touched[key] ? errors[key] : null);

  return (
    <Modal
      title={isEdit ? `Edit ${server.name}` : 'Register server node'}
      description={isEdit ? 'Update how this node is described and parsed.' : 'Add a banking node whose logs NiB Monitor ingests and correlates.'}
      onClose={saving ? undefined : onClose}
      dismissible={!saving}
      maxWidth="max-w-lg"
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary">
          <Server className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={submit} noValidate className="space-y-4">
        {error && (
          <p role="alert" className="rounded-xl border border-danger/25 bg-danger-soft px-3 py-2 text-sm text-danger">{error}</p>
        )}
        <Field
          label="Node name"
          required={!isEdit}
          error={show('name')}
          hint={isEdit ? 'The node name cannot be changed: stored logs reference it.' : 'e.g. nib-cards-srv01 — lower-case letters, digits and hyphens.'}
        >
          {(id) => (
            <Input
              id={id}
              value={form.name}
              onChange={set('name')}
              onBlur={touch('name')}
              readOnly={isEdit}
              disabled={isEdit}
              maxLength={64}
              autoComplete="off"
              spellCheck={false}
              className="font-mono"
              aria-invalid={Boolean(show('name'))}
            />
          )}
        </Field>
        <Field label="Display name" required error={show('displayName')}>
          {(id) => (
            <Input id={id} value={form.displayName} onChange={set('displayName')} onBlur={touch('displayName')} maxLength={150} aria-invalid={Boolean(show('displayName'))} />
          )}
        </Field>
        <Field label="IP address or hostname" required error={show('ipAddress')}>
          {(id) => (
            <Input
              id={id}
              value={form.ipAddress}
              onChange={set('ipAddress')}
              onBlur={touch('ipAddress')}
              maxLength={253}
              autoComplete="off"
              spellCheck={false}
              className="font-mono"
              aria-invalid={Boolean(show('ipAddress'))}
            />
          )}
        </Field>
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
          <Field label="Environment">
            {(id) => (
              <Select id={id} value={form.environment} onChange={set('environment')}>
                {ENVIRONMENTS.map((v) => <option key={v} value={v}>{v}</option>)}
              </Select>
            )}
          </Field>
          <Field label="Server type">
            {(id) => (
              <Select id={id} value={form.serverType} onChange={set('serverType')}>
                {SERVER_TYPES.map((v) => <option key={v} value={v}>{label(v)}</option>)}
              </Select>
            )}
          </Field>
        </div>
        <Field label="Log format" required error={show('logFormat')} hint="Files of this node are read with this format only; other shapes are rejected, never guessed.">
          {(id) => (
            <Select id={id} value={form.logFormat} onChange={set('logFormat')} onBlur={touch('logFormat')} aria-invalid={Boolean(show('logFormat'))}>
              <option value="">Choose a format…</option>
              {LOG_FORMATS.map((v) => <option key={v} value={v}>{LOG_FORMAT_LABELS[v] || label(v)}</option>)}
            </Select>
          )}
        </Field>
        <Field label="Description" error={show('description')} hint="Optional — shown to operators.">
          {(id) => (
            <Textarea id={id} value={form.description} onChange={set('description')} onBlur={touch('description')} maxLength={255} rows={3} />
          )}
        </Field>
        <fieldset className="space-y-3 rounded-xl border border-line p-4">
          <legend className="px-1 text-sm font-semibold text-fg">Ingestion profile</legend>
          <Field label="File-name patterns" error={show('fileNamePatterns')}
            hint="For files dropped directly into the watch folder, e.g. *superapp*, app-??.log (comma-separated, at most 5). Files in the node's own folder need none.">
            {(id) => <Input id={id} value={form.fileNamePatterns} onChange={set('fileNamePatterns')} onBlur={touch('fileNamePatterns')} maxLength={255} spellCheck={false} className="font-mono" aria-invalid={Boolean(show('fileNamePatterns'))} />}
          </Field>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <Field label="Time zone of the logs" error={show('timeZone')} hint="When times are written without an offset. Empty: the server's zone.">
              {(id) => (
                <>
                  <Input id={id} list={`${id}-zones`} value={form.timeZone} onChange={set('timeZone')} onBlur={touch('timeZone')} maxLength={64} spellCheck={false} aria-invalid={Boolean(show('timeZone'))} />
                  <datalist id={`${id}-zones`}>{COMMON_ZONES.map((z) => <option key={z} value={z} />)}</datalist>
                </>
              )}
            </Field>
            <Field label="Minimum level stored" hint="Warnings and errors are always kept.">
              {(id) => (
                <Select id={id} value={form.minLevel} onChange={set('minLevel')}>
                  {MIN_LEVEL_OPTIONS.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
                </Select>
              )}
            </Field>
            <Field label="Expected delivery interval (minutes)" error={show('expectedIntervalMinutes')}
              hint="Alerts when nothing arrives for twice this long; also widens the live alert window. Empty: no check.">
              {(id) => <Input id={id} type="number" min={1} max={10080} value={form.expectedIntervalMinutes} onChange={set('expectedIntervalMinutes')} onBlur={touch('expectedIntervalMinutes')} aria-invalid={Boolean(show('expectedIntervalMinutes'))} />}
            </Field>
            <Field label="Channel" error={show('channel')} hint="Channel of transactions that start on this node, e.g. SUPERAPP.">
              {(id) => <Input id={id} value={form.channel} onChange={(e) => setForm((f) => ({ ...f, channel: e.target.value.toUpperCase() }))} onBlur={touch('channel')} maxLength={50} spellCheck={false} className="font-mono" aria-invalid={Boolean(show('channel'))} />}
            </Field>
            <Field label="Position in the payment path" error={show('pipelineOrder')} hint="1 = entry point. Only breaks ties between hops logged at the same time.">
              {(id) => <Input id={id} type="number" min={1} max={99} value={form.pipelineOrder} onChange={set('pipelineOrder')} onBlur={touch('pipelineOrder')} aria-invalid={Boolean(show('pipelineOrder'))} />}
            </Field>
            <div className="flex items-end pb-2">
              <Switch checked={form.terminalHop} onChange={(v) => setForm((f) => ({ ...f, terminalHop: v }))} label="Final hop (core or switch completes the payment)" />
            </div>
          </div>
        </fieldset>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={saving}>Cancel</Button>
          <Button type="submit" loading={saving}>{isEdit ? 'Save changes' : 'Register server'}</Button>
        </div>
      </form>
    </Modal>
  );
}
