import React, { useCallback, useEffect, useState } from 'react';
import { ArrowLeftRight, BellRing, Lock, MessageSquarePlus, ScrollText, Siren, StickyNote, UserRound } from 'lucide-react';
import Modal from '../Modal';
import { Badge, Button, EmptyState, ErrorState, Field, LevelBadge, Select, SeverityBadge, Skeleton, StatusBadge, Textarea } from '../ui';
import { incidentsApi, getErrorMessage } from '../../api/client';
import { useToast } from '../Toast';
import { useAuth } from '../../auth/AuthContext';
import { PERMISSIONS } from '../../auth/permissions';
import { useWorkspace } from '../../layout/AppLayout';
import IncidentStatusBadge from './IncidentStatusBadge';
import { NOTE_MAX_LENGTH, formatDateTime, isClosed, parseNotes, transitionsFor } from './incidentModel';

function Fact({ label, children }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs font-medium text-muted">{label}</dt>
      <dd className="mt-0.5 text-sm text-fg break-words">{children}</dd>
    </div>
  );
}

function Section({ title, icon: Icon, children, count }) {
  return (
    <section className="space-y-3">
      <h3 className="flex items-center gap-2 text-sm font-semibold text-fg">
        {Icon && <Icon className="w-4 h-4 text-muted" aria-hidden="true" />}
        {title}
        {count != null && <span className="text-xs font-normal text-muted">({count})</span>}
      </h3>
      {children}
    </section>
  );
}

/**
 * Right-side sheet with the full incident record: facts, status workflow, ownership,
 * investigation notes and the correlated alert / transaction / logs.
 */
export default function IncidentDetailSheet({ incidentId, onClose, onChanged }) {
  const toast = useToast();
  const { can } = useAuth();
  const { openTrace } = useWorkspace();
  const canManage = can(PERMISSIONS.ALERTS_MANAGE);

  const [detail, setDetail] = useState(null);
  const [loading, setLoading] = useState(true);
  const [notFound, setNotFound] = useState(false);
  const [loadError, setLoadError] = useState(null);
  const [assignees, setAssignees] = useState([]);
  const [busy, setBusy] = useState(null);
  const [note, setNote] = useState('');

  const load = useCallback(async () => {
    try {
      const res = await incidentsApi.getIncident(incidentId);
      setDetail(res?.data || null);
      setNotFound(!res?.data?.incident);
      setLoadError(null);
    } catch (err) {
      if (err?.response?.status === 404) {
        setNotFound(true);
      } else {
        // a failure is not "not found": say what happened and offer a retry
        setLoadError(getErrorMessage(err, 'The incident could not be loaded.'));
      }
    } finally {
      setLoading(false);
    }
  }, [incidentId]);

  const retryLoad = () => {
    setLoading(true);
    setLoadError(null);
    load();
  };

  useEffect(() => {
    setLoading(true);
    setNotFound(false);
    setLoadError(null);
    setDetail(null);
    setNote('');
    load();
  }, [load]);

  useEffect(() => {
    if (!canManage) return undefined;
    let cancelled = false;
    incidentsApi
      .getAssignees()
      .then((res) => {
        if (!cancelled) setAssignees(Array.isArray(res?.data) ? res.data : []);
      })
      .catch(() => {
        if (!cancelled) setAssignees([]);
      });
    return () => {
      cancelled = true;
    };
  }, [canManage]);

  const incident = detail?.incident || null;
  const closed = isClosed(incident?.status);

  const mutate = async (key, action, successMessage) => {
    setBusy(key);
    try {
      await action();
      toast.success(successMessage);
      await load();
      onChanged?.();
      return true;
    } catch (err) {
      toast.error(getErrorMessage(err));
      if (err?.response?.status === 409) await load();
      return false;
    } finally {
      setBusy(null);
    }
  };

  const changeStatus = (to, label) =>
    mutate(`status:${to}`, () => incidentsApi.updateStatus(incidentId, to), `Incident #${incidentId}: ${label.toLowerCase()} done.`);

  const assign = (username) =>
    mutate(
      'assign',
      () => incidentsApi.assignIncident(incidentId, username || null),
      username ? `Incident #${incidentId} assigned to ${username}.` : `Incident #${incidentId} is now unassigned.`
    );

  const trimmedNote = note.trim();
  const noteValid = trimmedNote.length > 0 && note.length <= NOTE_MAX_LENGTH;
  const submitNote = async (e) => {
    e.preventDefault();
    if (!noteValid || closed) return;
    const ok = await mutate('note', () => incidentsApi.appendNote(incidentId, trimmedNote), 'Note added.');
    if (ok) setNote('');
  };

  const assigneeOptions = [...assignees];
  if (incident?.assignedTo && !assigneeOptions.some((a) => a.username === incident.assignedTo)) {
    assigneeOptions.push({ username: incident.assignedTo, fullName: incident.assignedTo });
  }
  const notes = parseNotes(incident?.investigationNotes);
  const relatedLogs = Array.isArray(detail?.relatedLogs) ? detail.relatedLogs : [];
  const alert = detail?.relatedAlert || null;
  const trace = detail?.relatedTransaction || null;

  return (
    <Modal
      variant="sheet"
      maxWidth="max-w-2xl"
      title={`Incident #${incidentId}`}
      onClose={onClose}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-danger-soft text-danger">
          <Siren className="w-4 h-4" aria-hidden="true" />
        </span>
      }
      footer={<Button variant="secondary" onClick={onClose}>Close</Button>}
    >
      {loading ? (
        <div className="space-y-4" aria-busy="true">
          <Skeleton className="h-6 w-2/3" />
          <Skeleton className="h-24 w-full rounded-xl" />
          <Skeleton className="h-32 w-full rounded-xl" />
        </div>
      ) : loadError && !incident ? (
        <ErrorState title="Incident could not be loaded" message={loadError} onRetry={retryLoad} />
      ) : notFound || !incident ? (
        <EmptyState icon={Siren} title="Incident not found" description="It may have been removed or you may not have access to it." />
      ) : (
        <div className="space-y-6">
          {/* Summary */}
          <div className="space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <SeverityBadge severity={incident.severity} />
              <IncidentStatusBadge status={incident.status} />
              {incident.occurrenceCount > 1 && <Badge tone="neutral">{incident.occurrenceCount} occurrences</Badge>}
            </div>
            <p className="text-base font-semibold text-fg break-words">{incident.title || 'Untitled incident'}</p>
            {incident.summary && incident.summary.trim() !== (incident.title || '').trim() && (
              <p className="text-sm text-muted whitespace-pre-line break-words">{incident.summary}</p>
            )}
          </div>

          <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-3 rounded-xl border border-line bg-surface-2 p-4">
            <Fact label="Server"><span className="font-mono">{incident.serverName || '—'}</span></Fact>
            <Fact label="Service">{incident.serviceName || '—'}</Fact>
            <Fact label="Transaction">
              {incident.transactionId ? (
                <button
                  type="button"
                  onClick={() => openTrace(incident.transactionId)}
                  className="font-mono text-primary hover:underline underline-offset-2 cursor-pointer"
                  aria-label={`Open trace ${incident.transactionId}`}
                >
                  {incident.transactionId}
                </button>
              ) : '—'}
            </Fact>
            <Fact label="Source alert">{incident.alertId ? `Alert #${incident.alertId}` : 'Manual'}</Fact>
            <Fact label="Opened"><span className="tabular">{formatDateTime(incident.createdAt)}</span></Fact>
            <Fact label="Last updated"><span className="tabular">{formatDateTime(incident.updatedAt || incident.createdAt)}</span></Fact>
            {(incident.resolvedBy || incident.resolvedAt) && (
              <Fact label="Resolved by">
                {incident.resolvedBy || '—'}
                {incident.resolvedAt && <span className="text-muted tabular"> · {formatDateTime(incident.resolvedAt)}</span>}
              </Fact>
            )}
          </dl>

          {/* Workflow + ownership */}
          {canManage && (
            <Section title="Workflow" icon={UserRound}>
              {closed ? (
                <p className="flex items-center gap-2 rounded-xl border border-line bg-surface-2 px-3 py-2.5 text-sm text-muted">
                  <Lock className="w-4 h-4 shrink-0" aria-hidden="true" />
                  Closed incidents are read-only.
                </p>
              ) : (
                <div className="space-y-4">
                  <div className="flex flex-wrap gap-2">
                    {transitionsFor(incident.status).map((t) => (
                      <Button
                        key={t.to}
                        size="sm"
                        variant={t.variant}
                        icon={t.icon}
                        loading={busy === `status:${t.to}`}
                        disabled={busy !== null && busy !== `status:${t.to}`}
                        onClick={() => changeStatus(t.to, t.label)}
                      >
                        {t.label}
                      </Button>
                    ))}
                  </div>
                  <Field label="Assignee" className="max-w-sm">
                    {(id) => (
                      <Select
                        id={id}
                        value={incident.assignedTo || ''}
                        disabled={busy !== null}
                        onChange={(e) => assign(e.target.value)}
                      >
                        <option value="">Unassigned</option>
                        {assigneeOptions.map((a) => (
                          <option key={a.username} value={a.username}>
                            {a.fullName && a.fullName !== a.username ? `${a.fullName} (@${a.username})` : `@${a.username}`}
                          </option>
                        ))}
                      </Select>
                    )}
                  </Field>
                </div>
              )}
            </Section>
          )}

          {/* Notes */}
          <Section title="Investigation notes" icon={StickyNote} count={notes.length}>
            {notes.length === 0 ? (
              <p className="text-sm text-muted">No notes yet.</p>
            ) : (
              <ol className="space-y-3 border-l-2 border-line pl-4" aria-label="Investigation notes">
                {notes.map((n, i) => (
                  <li key={i} className="relative">
                    <span className="absolute -left-[1.4rem] top-1.5 h-2.5 w-2.5 rounded-full bg-primary" aria-hidden="true" />
                    {(n.author || n.at) && (
                      <p className="text-xs text-muted">
                        {n.author && <span className="font-medium text-fg">{n.author}</span>}
                        {n.at && <span className="tabular">{n.author ? ' · ' : ''}{n.at}</span>}
                      </p>
                    )}
                    <p className="text-sm text-fg whitespace-pre-line break-words">{n.text}</p>
                  </li>
                ))}
              </ol>
            )}
            {canManage && !closed && (
              <form onSubmit={submitNote} className="space-y-2">
                <Field label="Add note" hint={`${note.length} / ${NOTE_MAX_LENGTH}`} error={note.length > NOTE_MAX_LENGTH ? `Notes are limited to ${NOTE_MAX_LENGTH} characters.` : null}>
                  {(id) => (
                    <Textarea
                      id={id}
                      value={note}
                      onChange={(e) => setNote(e.target.value)}
                      placeholder="Findings, actions taken, next steps…"
                    />
                  )}
                </Field>
                <div className="flex justify-end">
                  <Button type="submit" size="sm" icon={MessageSquarePlus} loading={busy === 'note'} disabled={!noteValid || (busy !== null && busy !== 'note')}>
                    Add note
                  </Button>
                </div>
              </form>
            )}
          </Section>

          {/* Correlation */}
          {alert && (
            <Section title="Source alert" icon={BellRing}>
              <div className="rounded-xl border border-line p-3 space-y-1.5">
                <div className="flex flex-wrap items-center gap-2">
                  <SeverityBadge severity={alert.severity} />
                  <span className="text-sm font-medium text-fg break-words">{alert.title}</span>
                </div>
                {alert.description && <p className="text-sm text-muted line-clamp-3 break-words">{alert.description}</p>}
                <p className="text-xs text-muted tabular">
                  Alert #{alert.id} · {formatDateTime(alert.createdAt)}
                  {alert.acknowledgedBy ? ` · acknowledged by ${alert.acknowledgedBy}` : ''}
                </p>
              </div>
            </Section>
          )}

          {trace && (
            <Section title="Correlated transaction" icon={ArrowLeftRight}>
              <div className="flex flex-wrap items-center gap-3 rounded-xl border border-line p-3 text-sm">
                <button
                  type="button"
                  onClick={() => openTrace(trace.transactionId)}
                  className="font-mono text-primary hover:underline underline-offset-2 cursor-pointer"
                >
                  {trace.transactionId}
                </button>
                <StatusBadge status={trace.status} />
                {trace.hopCount != null && <span className="text-muted">{trace.hopCount} hops</span>}
                {trace.totalLatencyMs != null && <span className="text-muted tabular">{trace.totalLatencyMs} ms</span>}
              </div>
            </Section>
          )}

          <Section title="Related logs" icon={ScrollText} count={relatedLogs.length}>
            {relatedLogs.length === 0 ? (
              <p className="text-sm text-muted">No logs are linked to this incident.</p>
            ) : (
              <ul className="divide-y divide-line rounded-xl border border-line">
                {relatedLogs.slice(0, 10).map((l) => (
                  <li key={l.id} className="px-3 py-2.5 space-y-1">
                    <div className="flex flex-wrap items-center gap-2 text-xs text-muted">
                      <LevelBadge level={l.logLevel} />
                      <span className="tabular">{formatDateTime(l.timestamp, true)}</span>
                      <span className="font-mono">{l.serverName}</span>
                    </div>
                    <p className="text-sm text-fg break-words">{l.message || '—'}</p>
                  </li>
                ))}
              </ul>
            )}
          </Section>
        </div>
      )}
    </Modal>
  );
}
