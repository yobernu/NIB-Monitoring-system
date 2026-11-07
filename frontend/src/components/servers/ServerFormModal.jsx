import React, { useState } from 'react';
import { Server } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Input, Select, Textarea } from '../ui';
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

const EMPTY = Object.freeze({
  name: '',
  displayName: '',
  ipAddress: '',
  environment: 'PRODUCTION',
  serverType: 'CHANNEL_API',
  logFormat: 'STANDARD',
  description: '',
});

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
          logFormat: LOG_FORMATS.includes(server.logFormat) ? server.logFormat : 'STANDARD',
          description: server.description || '',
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
  };
  const valid = !Object.values(errors).some(Boolean);

  const submit = async (e) => {
    e.preventDefault();
    setTouched({ name: true, displayName: true, ipAddress: true, description: true });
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
          <Field label="Log format">
            {(id) => (
              <Select id={id} value={form.logFormat} onChange={set('logFormat')}>
                {LOG_FORMATS.map((v) => <option key={v} value={v}>{label(v)}</option>)}
              </Select>
            )}
          </Field>
        </div>
        <Field label="Description" error={show('description')} hint="Optional — shown to operators.">
          {(id) => (
            <Textarea id={id} value={form.description} onChange={set('description')} onBlur={touch('description')} maxLength={255} rows={3} />
          )}
        </Field>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={saving}>Cancel</Button>
          <Button type="submit" loading={saving}>{isEdit ? 'Save changes' : 'Register server'}</Button>
        </div>
      </form>
    </Modal>
  );
}
