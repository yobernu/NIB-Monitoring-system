import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { AlertOctagon, CheckCircle2, ClipboardList, Plus, Search, Siren } from 'lucide-react';
import {
  Button,
  Card,
  EmptyState,
  PageHeader,
  Pagination,
  SearchInput,
  Select,
  SeverityBadge,
  Skeleton,
  StatCard,
  Table,
  TBody,
  TD,
  TH,
  THead,
  TR,
  ErrorState,
  StaleDataNotice,
} from '../components/ui';
import { incidentsApi, getErrorMessage } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import { PERMISSIONS } from '../auth/permissions';
import { useTelemetry, useVisiblePolling } from '../state/TelemetryProvider';
import IncidentStatusBadge from '../components/incidents/IncidentStatusBadge';
import IncidentDetailSheet from '../components/incidents/IncidentDetailSheet';
import NewIncidentModal from '../components/incidents/NewIncidentModal';
import { INCIDENT_SEVERITIES, INCIDENT_STATUSES, STATUS_LABELS, formatDateTime, nodeName } from '../components/incidents/incidentModel';

export const INCIDENT_PAGE_SIZE = 15;
const POLL_MS = 15000;
const DEFAULT_FILTERS = Object.freeze({ status: 'ALL', severity: 'ALL', server: 'ALL', search: '' });

/** UI filters -> GET /api/incidents query params ('ALL' and blanks are never sent). */
export function toIncidentParams(filters, page) {
  const params = { page, size: INCIDENT_PAGE_SIZE };
  if (filters.status !== 'ALL') params.status = filters.status;
  if (filters.severity !== 'ALL') params.severity = filters.severity;
  if (filters.server !== 'ALL') params.server = filters.server;
  if (filters.search.trim()) params.search = filters.search.trim();
  return params;
}

const capitalize = (s) => s.charAt(0) + s.slice(1).toLowerCase();

/** /incidents — tracked incident workflow (ALERTS_MANAGE). `?open={id}` opens an incident's detail sheet. */
export default function IncidentsPage() {
  const { can } = useAuth();
  const canManage = can(PERMISSIONS.ALERTS_MANAGE);
  const { servers, refreshAll, version } = useTelemetry();
  const [searchParams, setSearchParams] = useSearchParams();

  const [filters, setFilters] = useState({ ...DEFAULT_FILTERS });
  const [searchText, setSearchText] = useState('');
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ incidents: [], totalItems: 0, totalPages: 1 });
  const [summary, setSummary] = useState(null);
  const [summaryFailed, setSummaryFailed] = useState(false);
  const [loading, setLoading] = useState(true);
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState(null);
  const requestSeq = useRef(0);

  const openParam = searchParams.get('open');
  const openId = openParam && /^\d+$/.test(openParam) ? Number(openParam) : null;

  const load = useCallback(
    async (targetPage, currentFilters, silent = false) => {
      const seq = ++requestSeq.current;
      if (!silent) setLoading(true);
      try {
        const [listRes, summaryRes] = await Promise.all([
          incidentsApi.getIncidents(toIncidentParams(currentFilters, targetPage)),
          incidentsApi.getSummary().catch(() => ({ failed: true })),
        ]);
        if (seq !== requestSeq.current) return;
        const body = listRes?.data || {};
        setData({
          incidents: Array.isArray(body.incidents) ? body.incidents : [],
          totalItems: Number(body.totalItems) || 0,
          totalPages: Number(body.totalPages) || 1,
        });
        if (summaryRes?.data) {
          setSummary(summaryRes.data);
          setSummaryFailed(false);
        } else if (summaryRes?.failed) {
          setSummaryFailed(true); // keep the last good counts (if any); never show invented zeros
        }
        setError(null);
      } catch (err) {
        if (seq !== requestSeq.current) return;
        // the last good list stays on screen; the reason is shown with a Retry action
        if (!silent) setError(getErrorMessage(err, 'Incidents could not be loaded.'));
      } finally {
        // The newest request ends the spinner, even a background refresh that superseded a user's request
        if (seq === requestSeq.current) setLoading(false);
      }
    },
    []
  );

  useEffect(() => {
    load(page, filters);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, page]);

  // Manual "refresh all" from the shell
  useEffect(() => {
    if (version > 0) load(page, filters, true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [version]);

  useVisiblePolling(() => load(page, filters, true), POLL_MS);

  const setFilter = (key, value) => {
    setFilters((f) => ({ ...f, [key]: value }));
    setPage(0);
  };

  const submitSearch = (e) => {
    e.preventDefault();
    setFilter('search', searchText);
  };

  const openIncident = (id) => {
    const next = new URLSearchParams(searchParams);
    next.set('open', String(id));
    setSearchParams(next);
  };

  const closeIncident = () => {
    const next = new URLSearchParams(searchParams);
    next.delete('open');
    setSearchParams(next, { replace: true });
  };

  const afterMutation = () => {
    load(page, filters, true);
    refreshAll?.();
  };

  const nodes = (Array.isArray(servers) ? servers : []).map(nodeName).filter(Boolean);
  const incidents = data.incidents;
  const s = summary || {};
  const count = (v) => (summary ? (Number(v) || 0).toLocaleString() : '—');
  const unavailable = summaryFailed && !summary ? 'Counts unavailable' : null;
  const showSkeleton = loading && incidents.length === 0;

  return (
    <div className="space-y-6">
      <PageHeader
        description="Track operational problems from detection to closure: ownership, investigation notes and the correlated alerts, transactions and logs."
        actions={
          canManage && (
            <Button icon={Plus} onClick={() => setCreating(true)}>
              New incident
            </Button>
          )
        }
      />

      <div className="grid grid-cols-2 xl:grid-cols-4 gap-4">
        <StatCard testId="incidents-open" label="Open" value={count(s.open)} icon={Siren} tone="danger" footnote={unavailable || 'Awaiting investigation'} />
        <StatCard testId="incidents-investigating" label="Investigating" value={count(s.investigating)} icon={Search} tone="warning" footnote={unavailable || 'Being worked on'} />
        <StatCard testId="incidents-resolved" label="Resolved" value={count(s.resolved)} icon={CheckCircle2} tone="success" footnote={unavailable || `${count(s.closed)} closed`} />
        <StatCard testId="incidents-critical" label="Critical" value={count(s.critical)} icon={AlertOctagon} tone="critical" footnote={unavailable || `${count(s.high)} high severity`} />
      </div>

      <Card padded={false} className="overflow-hidden" aria-label="Incidents">
        <div className="flex flex-wrap items-center gap-3 px-5 py-4 border-b border-line">
          <form onSubmit={submitSearch} role="search" className="w-full sm:w-auto sm:flex-1 sm:max-w-sm">
            <SearchInput
              size="sm"
              aria-label="Search incidents"
              placeholder="Search title, transaction or assignee…"
              value={searchText}
              maxLength={200}
              onChange={(e) => setSearchText(e.target.value)}
            />
          </form>
          <div className="flex flex-wrap items-center gap-2 sm:ml-auto">
            <Select size="sm" aria-label="Status" value={filters.status} onChange={(e) => setFilter('status', e.target.value)}>
              <option value="ALL">All statuses</option>
              {INCIDENT_STATUSES.map((st) => (
                <option key={st} value={st}>{STATUS_LABELS[st]}</option>
              ))}
            </Select>
            <Select size="sm" aria-label="Severity" value={filters.severity} onChange={(e) => setFilter('severity', e.target.value)}>
              <option value="ALL">All severities</option>
              {INCIDENT_SEVERITIES.map((sv) => (
                <option key={sv} value={sv}>{capitalize(sv)}</option>
              ))}
            </Select>
            <Select size="sm" aria-label="Server" value={filters.server} onChange={(e) => setFilter('server', e.target.value)}>
              <option value="ALL">All servers</option>
              {nodes.map((n) => (
                <option key={n} value={n}>{n}</option>
              ))}
            </Select>
          </div>
        </div>

        {error && data.incidents.length > 0 && (
          <StaleDataNotice className="mx-5 mt-4" message={error} retrying={loading} onRetry={() => load(page, filters)} />
        )}

        <Table caption="Incidents">
          <THead>
            <tr>
              <TH>Incident</TH>
              <TH>Severity</TH>
              <TH>Status</TH>
              <TH className="hidden md:table-cell">Server</TH>
              <TH className="hidden lg:table-cell">Assignee</TH>
              <TH className="hidden sm:table-cell">Updated</TH>
            </tr>
          </THead>
          <TBody>
            {showSkeleton &&
              [0, 1, 2, 3].map((i) => (
                <tr key={`sk-${i}`} aria-hidden="true">
                  <TD><Skeleton className="h-4 w-56" /></TD>
                  <TD><Skeleton className="h-5 w-16" /></TD>
                  <TD><Skeleton className="h-5 w-20" /></TD>
                  <TD className="hidden md:table-cell"><Skeleton className="h-4 w-32" /></TD>
                  <TD className="hidden lg:table-cell"><Skeleton className="h-4 w-24" /></TD>
                  <TD className="hidden sm:table-cell"><Skeleton className="h-4 w-24" /></TD>
                </tr>
              ))}

            {!showSkeleton && incidents.length === 0 && error && (
              <tr>
                <td colSpan={6}>
                  <ErrorState title="Incidents could not be loaded" message={error} onRetry={() => load(page, filters)} />
                </td>
              </tr>
            )}

            {!showSkeleton && incidents.length === 0 && !error && (
              <tr>
                <td colSpan={6}>
                  <EmptyState
                    icon={ClipboardList}
                    title="No incidents match these filters"
                    description="Escalate an alert or open a new incident to start tracking a problem."
                  />
                </td>
              </tr>
            )}

            {!showSkeleton &&
              incidents.map((inc) => (
                <TR
                  key={inc.id}
                  onClick={() => openIncident(inc.id)}
                  selected={inc.id === openId}
                  label={`Open incident #${inc.id}: ${inc.title || 'Untitled incident'}`}
                >
                  <TD className="min-w-[16rem]">
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        openIncident(inc.id);
                      }}
                      aria-label={`Open incident #${inc.id}`}
                      className="block text-left cursor-pointer group"
                    >
                      <span className="text-xs font-mono text-muted">#{inc.id}</span>
                      <span className="block max-w-[28rem] truncate font-medium text-fg group-hover:text-primary">
                        {inc.title || 'Untitled incident'}
                      </span>
                      {inc.summary && inc.summary.trim() !== (inc.title || '').trim() && (
                        <span className="block max-w-[28rem] truncate text-xs text-muted">{inc.summary}</span>
                      )}
                    </button>
                  </TD>
                  <TD><SeverityBadge severity={inc.severity} /></TD>
                  <TD><IncidentStatusBadge status={inc.status} /></TD>
                  <TD className="hidden md:table-cell font-mono text-xs whitespace-nowrap">{inc.serverName || '—'}</TD>
                  <TD className="hidden lg:table-cell whitespace-nowrap">
                    {inc.assignedTo ? <span className="text-fg">@{inc.assignedTo}</span> : <span className="text-muted">Unassigned</span>}
                  </TD>
                  <TD className="hidden sm:table-cell text-xs text-muted tabular whitespace-nowrap">
                    {formatDateTime(inc.updatedAt || inc.createdAt)}
                  </TD>
                </TR>
              ))}
          </TBody>
        </Table>

        <Pagination
          page={page}
          totalPages={data.totalPages}
          totalItems={data.totalItems}
          pageSize={INCIDENT_PAGE_SIZE}
          itemLabel="incidents"
          disabled={loading}
          onPageChange={setPage}
        />
      </Card>

      {openId != null && <IncidentDetailSheet key={openId} incidentId={openId} onClose={closeIncident} onChanged={afterMutation} />}

      {creating && (
        <NewIncidentModal
          servers={servers}
          onClose={() => setCreating(false)}
          onCreated={(created) => {
            setCreating(false);
            afterMutation();
            if (created?.id != null) openIncident(created.id);
          }}
        />
      )}
    </div>
  );
}
