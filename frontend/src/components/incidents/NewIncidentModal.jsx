import React, { useState } from 'react';
import { Siren } from 'lucide-react';
import Modal from '../Modal';
import { Button, Field, Input, Select, Textarea } from '../ui';
import { incidentsApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import { INCIDENT_SEVERITIES, SUMMARY_MAX_LENGTH, nodeName } from './incidentModel';

const TX_PATTERN = /^[A-Za-z0-9_-]{1,100}$/;

/** Manual incident creation (ALERTS_MANAGE). Resolves with the created IncidentDTO via onCreated. */
export default function NewIncidentModal({ servers = [], onClose, onCreated }) {
  const toast = useToast();
  const nodes = (Array.isArray(servers) ? servers : []).map(nodeName).filter(Boolean);
  const [form, setForm] = useState({
    title: '',
    serverName: nodes[0] || '',
    severity: 'HIGH',
    summary: '',
    transactionId: '',
  });
  const [saving, setSaving] = useState(false);

  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value }));
  const summary = form.summary.trim();
  const txId = form.transactionId.trim();
  const txInvalid = txId !== '' && !TX_PATTERN.test(txId);
  const canSubmit = Boolean(form.serverName) && summary.length > 0 && summary.length <= SUMMARY_MAX_LENGTH && !txInvalid && !saving;

  const submit = async (e) => {
    e.preventDefault();
    if (!canSubmit) return;
    setSaving(true);
    try {
      const payload = { serverName: form.serverName, severity: form.severity, summary };
      if (form.title.trim()) payload.title = form.title.trim();
      if (txId) payload.transactionId = txId;
      const res = await incidentsApi.createIncident(payload);
      const newId = res?.data?.id;
      toast.success(newId != null ? `Incident #${newId} created.` : 'Incident created.');
      onCreated?.(res?.data);
    } catch (err) {
      toast.error('Could not create incident: ' + getErrorMessage(err));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title="New incident"
      description="Open a tracked incident for an operational problem that needs investigation."
      onClose={saving ? undefined : onClose}
      dismissible={!saving}
      maxWidth="max-w-lg"
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-danger-soft text-danger">
          <Siren className="w-4 h-4" aria-hidden="true" />
        </span>
      }
    >
      <form onSubmit={submit} className="space-y-4" noValidate>
        <Field label="Title" hint="Optional — a short headline for the incident.">
          {(id) => <Input id={id} value={form.title} onChange={set('title')} maxLength={255} placeholder="e.g. EthSwitch timeouts on instant transfers" />}
        </Field>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Server" required>
            {(id) => (
              <Select id={id} value={form.serverName} onChange={set('serverName')}>
                {nodes.length === 0 && <option value="">No servers available</option>}
                {nodes.map((n) => (
                  <option key={n} value={n}>{n}</option>
                ))}
              </Select>
            )}
          </Field>
          <Field label="Severity" required>
            {(id) => (
              <Select id={id} value={form.severity} onChange={set('severity')}>
                {INCIDENT_SEVERITIES.map((s) => (
                  <option key={s} value={s}>{s.charAt(0) + s.slice(1).toLowerCase()}</option>
                ))}
              </Select>
            )}
          </Field>
        </div>
        <Field label="Summary" required hint={`${summary.length} / ${SUMMARY_MAX_LENGTH}`}>
          {(id) => (
            <Textarea
              id={id}
              value={form.summary}
              onChange={set('summary')}
              maxLength={SUMMARY_MAX_LENGTH}
              aria-required="true"
              placeholder="What is happening, since when, and what is affected?"
            />
          )}
        </Field>
        <Field label="Transaction ID" hint="Optional — link a correlated transaction." error={txInvalid ? 'Use letters, digits, "-" or "_" only.' : null}>
          {(id) => <Input id={id} value={form.transactionId} onChange={set('transactionId')} maxLength={100} className="font-mono" placeholder="TX-NIB-10001" />}
        </Field>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="secondary" onClick={onClose} disabled={saving}>Cancel</Button>
          <Button type="submit" icon={Siren} loading={saving} disabled={!canSubmit}>Create incident</Button>
        </div>
      </form>
    </Modal>
  );
}
