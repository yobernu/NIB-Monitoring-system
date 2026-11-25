import React, { useState, useEffect, useRef } from 'react';
import { Link } from 'react-router-dom';
import { BellRing, CheckCircle2, Clock, Mail, RefreshCw, Server, ShieldAlert, ArrowLeftRight, Siren, Workflow } from 'lucide-react';
import { alertsApi, incidentsApi, getErrorMessage } from '../api/client';
import { useTelemetry, useVisiblePolling } from '../state/TelemetryProvider';
import { useToast } from './Toast';
import { useAuth } from '../auth/AuthContext';
import { PERMISSIONS } from '../auth/permissions';
import {
  Badge, Button, Card, EmptyState, ErrorState, PageHeader, Pagination, SearchInput, Select, SeverityBadge, Skeleton,
  StaleDataNotice, StatCard,
} from './ui';

const PAGE_SIZE = 15;
const POLL_MS = 15000;

/** Alerts raised by the server-side rules engine carry a ruleKey such as "BURST:nib-superapp-srv01". */
const RULE_LABELS = Object.freeze({
  LOG: 'Log entry',
  BURST: 'Error burst',
  LATENCY: 'High latency',
  NODE_STATUS: 'Node health',
  SILENCE: 'No telemetry',
  TIMEOUT: 'Timed-out transactions',
  BACKFILL: 'Back-filled errors',
  INGESTION_FAILED: 'Ingestion failed',
  INGESTION_REJECTED: 'File rejected',
  STUCK_FILE: 'Delivery stuck',
  DISK_LOW: 'Disk low',
});

export function ruleLabel(ruleKey) {
  if (!ruleKey || typeof ruleKey !== 'string') return null;
  const kind = ruleKey.split(':')[0].toUpperCase();
  return RULE_LABELS[kind] || 'Rule';
}
const SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'];
const SEVERITY_TONES = { CRITICAL: 'critical', HIGH: 'danger', MEDIUM: 'warning', LOW: 'neutral' };

function formatTime(value) {
  return value ? String(value).replace('T', ' ').substring(0, 19) : '—';
}

export default function AlertsViewer({ alerts: initialAlerts = [], onAlertUpdated = () => {} }) {
  const [alerts, setAlerts] = useState(Array.isArray(initialAlerts) ? initialAlerts : []);
  const [filterSeverity, setFilterSeverity] = useState('ALL');
  const [filterStatus, setFilterStatus] = useState('ALL');
  // `search` is the text being typed; `appliedSearch` the submitted one (the only one sent, also by polling)
  const [search, setSearch] = useState('');
  const [appliedSearch, setAppliedSearch] = useState('');
  const requestSeq = useRef(0);
  const { version } = useTelemetry() || {};
  const [currentPage, setCurrentPage] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [totalItems, setTotalItems] = useState(0);
  const [unacknowledged, setUnacknowledged] = useState(null);
  const [loading, setLoading] = useState(false);
  const [actionLoading, setActionLoading] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const toast = useToast();
  const { can } = useAuth();
  const canManage = can(PERMISSIONS.ALERTS_MANAGE);

  const fetchAlerts = async (page = 0, currentSeverity = filterSeverity, currentStatus = filterStatus, currentSearch = appliedSearch, silent = false) => {
    const seq = ++requestSeq.current;
    if (!silent) setLoading(true);
    try {
      const params = {
        page,
        size: PAGE_SIZE,
        sortBy: 'createdAt',
        direction: 'desc'
      };

      if (currentSeverity && currentSeverity !== 'ALL') {
        params.severity = currentSeverity;
      }

      if (currentStatus === 'PENDING') {
        params.acknowledged = false;
      } else if (currentStatus === 'ACKNOWLEDGED') {
        params.acknowledged = true;
      }

      if (currentSearch && currentSearch.trim()) {
        params.search = currentSearch.trim();
      }

      const res = await alertsApi.getAlerts(params);
      if (seq !== requestSeq.current) return; // a newer request (other filter or page) answers instead
      if (res.data) {
        if (Array.isArray(res.data)) {
          setAlerts(res.data);
          setTotalItems(res.data.length);
          setTotalPages(Math.ceil(res.data.length / PAGE_SIZE) || 1);
          setCurrentPage(page);
          setUnacknowledged(null);
        } else {
          setAlerts(res.data.alerts || []);
          setCurrentPage(res.data.currentPage || 0);
          setTotalPages(res.data.totalPages || 1);
          setTotalItems(res.data.totalItems || 0);
          setUnacknowledged(typeof res.data.unacknowledgedCount === 'number' ? res.data.unacknowledgedCount : null);
        }
      }
      setLoadError(null);
    } catch (err) {
      if (seq !== requestSeq.current) return;
      // keep the last good list; a failed background poll only replaces an earlier error message
      if (!silent || loadError) setLoadError(getErrorMessage(err, 'Alerts could not be loaded.'));
      console.error('Failed to fetch paginated alerts:', err);
    } finally {
      // the newest request ends the spinner, even a background refresh that superseded a user's request
      if (seq === requestSeq.current) setLoading(false);
    }
  };

  // Keep the triage list current while the tab is visible (new alerts, acknowledgements by colleagues)
  useVisiblePolling(() => fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch, true), POLL_MS);

  useEffect(() => {
    fetchAlerts(0, filterSeverity, filterStatus, appliedSearch);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filterSeverity, filterStatus, appliedSearch]);

  // "Refresh" in the shell reloads the current page
  useEffect(() => {
    if (version > 0) fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch, true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [version]);

  const handleSearchSubmit = (e) => {
    e.preventDefault();
    const next = search.trim();
    if (next === appliedSearch) fetchAlerts(0, filterSeverity, filterStatus, next);
    else setAppliedSearch(next);
  };

  const handleAcknowledge = async (id) => {
    if (!canManage) return;
    setActionLoading('ack_' + id);
    try {
      await alertsApi.acknowledge(id);
      fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch);
      if (onAlertUpdated) onAlertUpdated();
    } catch (err) {
      toast.error('Failed to acknowledge alert: ' + getErrorMessage(err));
    } finally {
      setActionLoading(null);
    }
  };

  const handleDispatchEmail = async (id) => {
    if (!canManage) return;
    setActionLoading('email_' + id);
    try {
      const res = await alertsApi.dispatchEmail(id);
      // Only a confirmed delivery counts as success; disabled or failed gateways are reported honestly
      if (res?.data?.dispatched === true) {
        toast.success(res?.data?.message || 'Email alert dispatched to the operations desk.');
      } else {
        toast.error(res?.data?.message || 'Email was not sent.');
      }
      fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch);
      if (onAlertUpdated) onAlertUpdated();
    } catch (err) {
      toast.error('Failed to dispatch email alert: ' + getErrorMessage(err));
    } finally {
      setActionLoading(null);
    }
  };

  const handleEscalateIncident = async (alertItem) => {
    if (!canManage) return;
    setActionLoading('inc_' + alertItem.id);
    try {
      const res = await incidentsApi.createIncident({
        title: alertItem.title,
        serverName: alertItem.serverName,
        serviceName: alertItem.serviceName,
        severity: alertItem.severity,
        summary: alertItem.description,
        alertId: alertItem.id,
        transactionId: alertItem.transactionId,
        investigationNotes: `Escalated from Alert #${alertItem.id} (${alertItem.severity})`
      });
      const incidentId = res?.data?.id;
      toast.success(
        incidentId != null
          ? `Alert #${alertItem.id} escalated to incident #${incidentId}.`
          : `Alert #${alertItem.id} escalated to an incident ticket.`
      );
      fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch);
      if (onAlertUpdated) onAlertUpdated();
    } catch (err) {
      if (err?.response?.status === 409) {
        // Already escalated (possibly by a colleague): show the server's message and pick up the incident link
        toast.error(getErrorMessage(err));
        fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch);
      } else {
        toast.error('Failed to escalate alert to incident: ' + getErrorMessage(err));
      }
    } finally {
      setActionLoading(null);
    }
  };

  const safeAlerts = (Array.isArray(alerts) ? alerts : []).filter(Boolean);
  const severityCounts = SEVERITIES.map((s) => ({ severity: s, count: safeAlerts.filter((a) => a.severity === s).length }));
  const pendingOnPage = safeAlerts.filter((a) => !a.acknowledged).length;

  return (
    <div className="space-y-6">
      <PageHeader
        description="Operational alerts raised from ERROR and CRITICAL events. Acknowledge, escalate to an incident or notify the operations desk."
        actions={
          <Button
            variant="secondary"
            size="sm"
            icon={RefreshCw}
            loading={loading}
            onClick={() => fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch)}
          >
            Refresh
          </Button>
        }
      />

      {/* Summary */}
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <StatCard
          label="Matching current filters"
          value={(Number(totalItems) || 0).toLocaleString()}
          icon={BellRing}
          tone="primary"
          footnote="All pages, with the filters below applied"
        />
        <StatCard
          label="Awaiting acknowledgement"
          value={unacknowledged == null ? '—' : unacknowledged.toLocaleString()}
          icon={Clock}
          tone={unacknowledged ? 'danger' : 'success'}
          footnote="All alerts, regardless of filters"
        />
        <div className="bg-surface border border-line rounded-2xl shadow-card p-4 flex flex-col gap-3 min-w-0">
          <span className="text-sm font-medium text-muted">Severity on this page</span>
          <ul className="flex flex-wrap gap-2" aria-label="Alert count by severity on this page">
            {severityCounts.map(({ severity, count }) => (
              <li key={severity}>
                <Badge tone={count > 0 ? SEVERITY_TONES[severity] : 'neutral'}>
                  <span className="capitalize">{severity.toLowerCase()}</span>
                  <span className="font-semibold tabular">{count}</span>
                </Badge>
              </li>
            ))}
          </ul>
          <p className="text-xs text-muted">{pendingOnPage} pending action on this page</p>
        </div>
      </div>

      <Card padded={false} aria-label="Alerts">
        {/* Toolbar */}
        <div className="flex flex-wrap items-center gap-3 px-5 py-4 border-b border-line">
          <form onSubmit={handleSearchSubmit} role="search" className="w-full sm:w-auto sm:flex-1 sm:max-w-sm">
            <SearchInput
              size="sm"
              aria-label="Search alerts"
              placeholder="Search alerts / server..."
              value={search}
              maxLength={200}
              onChange={(e) => setSearch(e.target.value)}
            />
          </form>
          <div className="flex flex-wrap items-center gap-2 sm:ml-auto">
            <Select size="sm" aria-label="Status" value={filterStatus} onChange={(e) => setFilterStatus(e.target.value)}>
              <option value="ALL">All Status</option>
              <option value="PENDING">Pending Action</option>
              <option value="ACKNOWLEDGED">Acknowledged</option>
            </Select>
            <Select size="sm" aria-label="Severity" value={filterSeverity} onChange={(e) => setFilterSeverity(e.target.value)}>
              <option value="ALL">All Severities</option>
              <option value="CRITICAL">Critical</option>
              <option value="HIGH">High</option>
              <option value="MEDIUM">Medium</option>
              <option value="LOW">Low</option>
            </Select>
          </div>
        </div>

        {loadError && safeAlerts.length > 0 && (
          <StaleDataNotice
            className="mx-5 mt-4"
            message={loadError}
            retrying={loading}
            onRetry={() => fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch)}
          />
        )}

        {/* List */}
        {loading && safeAlerts.length === 0 ? (
          <div className="divide-y divide-line" aria-busy="true">
            {[0, 1, 2].map((i) => (
              <div key={i} className="px-5 py-4 space-y-2.5">
                <Skeleton className="h-4 w-1/3" />
                <Skeleton className="h-3 w-2/3" />
                <Skeleton className="h-3 w-1/4" />
              </div>
            ))}
          </div>
        ) : safeAlerts.length === 0 && loadError ? (
          <ErrorState
            title="Alerts could not be loaded"
            message={loadError}
            onRetry={() => fetchAlerts(currentPage, filterSeverity, filterStatus, appliedSearch)}
          />
        ) : safeAlerts.length === 0 ? (
          <EmptyState
            icon={CheckCircle2}
            title="No alerts match the selected filters."
            description="Adjust the severity, status or search to see other alerts."
          />
        ) : (
          <ul className="divide-y divide-line">
            {safeAlerts.map((alert) => (
              <li key={alert.id} className="px-5 py-4 flex flex-col lg:flex-row lg:items-start gap-3 lg:gap-6">
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <SeverityBadge severity={alert.severity} />
                    {ruleLabel(alert.ruleKey) && (
                      <Badge tone="info" title={`Raised by the alert rules engine (${alert.ruleKey})`}>
                        <Workflow className="w-3 h-3" aria-hidden="true" />
                        {ruleLabel(alert.ruleKey)}
                      </Badge>
                    )}
                    <h3 className="text-sm font-semibold text-fg break-words min-w-0">{alert.title}</h3>
                  </div>
                  {alert.description && (
                    <p className="mt-1.5 text-sm text-muted line-clamp-2 break-words">{alert.description}</p>
                  )}
                  <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-muted">
                    <span className="inline-flex items-center gap-1.5 font-mono">
                      <Server className="w-3.5 h-3.5" aria-hidden="true" />
                      {alert.serverName}
                    </span>
                    <span className="inline-flex items-center gap-1.5 tabular">
                      <Clock className="w-3.5 h-3.5" aria-hidden="true" />
                      {formatTime(alert.createdAt)}
                    </span>
                    {alert.transactionId && (
                      <span className="inline-flex items-center gap-1.5 font-mono text-primary">
                        <ArrowLeftRight className="w-3.5 h-3.5" aria-hidden="true" />
                        {alert.transactionId}
                      </span>
                    )}
                    {alert.incidentId != null && (
                      <Link
                        to={`/incidents?open=${encodeURIComponent(alert.incidentId)}`}
                        className="inline-flex items-center gap-1.5 rounded-full border border-primary/20 bg-primary-soft px-2 py-0.5 font-medium text-primary hover:underline underline-offset-2"
                        aria-label={`Escalated to incident #${alert.incidentId} — open incident`}
                      >
                        <Siren className="w-3 h-3" aria-hidden="true" />
                        Escalated · INC #{alert.incidentId}
                      </Link>
                    )}
                    {alert.acknowledged ? (
                      <span className="inline-flex items-center gap-1.5 font-medium text-success">
                        <CheckCircle2 className="w-3.5 h-3.5" aria-hidden="true" />
                        <span>{alert.acknowledgedBy ? `Acknowledged by ${alert.acknowledgedBy}` : 'Acknowledged'}</span>
                      </span>
                    ) : (
                      <Badge tone="danger" dot>Pending action</Badge>
                    )}
                  </div>
                </div>

                {canManage && (
                  <div className="flex flex-wrap items-center gap-2 lg:justify-end lg:shrink-0">
                    {alert.incidentId == null && (
                      <Button
                        size="sm"
                        variant="danger-soft"
                        icon={ShieldAlert}
                        loading={actionLoading === 'inc_' + alert.id}
                        onClick={() => handleEscalateIncident(alert)}
                        title="Escalate this alert to a tracked incident"
                      >
                        Escalate to Incident
                      </Button>
                    )}
                    <Button
                      size="sm"
                      variant="secondary"
                      icon={Mail}
                      loading={actionLoading === 'email_' + alert.id}
                      onClick={() => handleDispatchEmail(alert.id)}
                    >
                      Dispatch Email
                    </Button>
                    {!alert.acknowledged && (
                      <Button
                        size="sm"
                        variant="primary"
                        loading={actionLoading === 'ack_' + alert.id}
                        onClick={() => handleAcknowledge(alert.id)}
                      >
                        Acknowledge
                      </Button>
                    )}
                  </div>
                )}
              </li>
            ))}
          </ul>
        )}

        <Pagination
          page={currentPage}
          totalPages={totalPages}
          totalItems={totalItems}
          pageSize={PAGE_SIZE}
          itemLabel="alerts"
          disabled={loading}
          onPageChange={(p) => fetchAlerts(p, filterSeverity, filterStatus, appliedSearch)}
        />
      </Card>
    </div>
  );
}
