import React, { useState } from 'react';
import { Plus, ScrollText, X } from 'lucide-react';
import ServerCards from '../components/ServerCards';
import ServerFormModal from '../components/servers/ServerFormModal';
import DeleteServerModal from '../components/servers/DeleteServerModal';
import LogViewer from '../components/LogViewer';
import { Button, CardHeader, PageHeader } from '../components/ui';
import { useTelemetry } from '../state/TelemetryProvider';
import { useLogQuery, DEFAULT_LOG_FILTERS } from '../hooks/useLogQuery';
import { useWorkspace } from '../layout/AppLayout';
import { useToast } from '../components/Toast';
import { useAuth } from '../auth/AuthContext';
import { PERMISSIONS } from '../auth/permissions';
import { serversApi, getErrorMessage } from '../api/client';

/** /servers — node health, status override, uploads, and the logs of the selected node. */
export default function ServersPage() {
  const { servers, refreshAll, loadServers } = useTelemetry();
  const { openTrace } = useWorkspace();
  const { can, isAdmin } = useAuth();
  const toast = useToast();
  const [filters, setFilters] = useState({ ...DEFAULT_LOG_FILTERS });
  // { mode: 'create' | 'edit' | 'delete', server? } — node administration is ROLE_ADMIN only
  const [adminDialog, setAdminDialog] = useState(null);
  const query = useLogQuery(filters);

  const nodeList = Array.isArray(servers) ? servers.filter(Boolean) : [];
  const counts = nodeList.reduce(
    (acc, s) => {
      const st = (s.status || '').toUpperCase();
      if (st === 'ONLINE') acc.online += 1;
      else if (st === 'DEGRADED') acc.degraded += 1;
      else acc.offline += 1;
      return acc;
    },
    { online: 0, degraded: 0, offline: 0 }
  );
  const selected = filters.serverName && filters.serverName !== 'ALL' ? filters.serverName : null;

  const selectServer = (name) => setFilters((f) => ({ ...f, serverName: name || 'ALL' }));

  const updateStatus = async (serverName, status) => {
    if (!can(PERMISSIONS.SERVERS_MANAGE)) return;
    try {
      await serversApi.updateStatus(serverName, status);
      toast.success(`${serverName} marked ${status}.`);
      loadServers();
    } catch (err) {
      toast.error('Failed to update server status: ' + getErrorMessage(err));
    }
  };

  const afterNodeChange = () => {
    loadServers();
    refreshAll();
  };

  const afterDelete = (name) => {
    if (selected === name) selectServer(null);
    afterNodeChange();
  };

  return (
    <div className="space-y-6">
      <PageHeader
        actions={
          isAdmin && (
            <Button icon={Plus} onClick={() => setAdminDialog({ mode: 'create' })}>
              Add server
            </Button>
          )
        }
        description={
          nodeList.length
            ? `${nodeList.length} core banking nodes · ${counts.online} online, ${counts.degraded} degraded, ${counts.offline} offline. Select a node to inspect its logs.`
            : 'Core banking nodes, health and log ingestion.'
        }
      />

      <ServerCards
        servers={nodeList}
        selectedServer={selected}
        onSelectServer={selectServer}
        onUpdateStatus={updateStatus}
        onLogUploaded={refreshAll}
        onEdit={isAdmin ? (server) => setAdminDialog({ mode: 'edit', server }) : undefined}
        onDelete={isAdmin ? (server) => setAdminDialog({ mode: 'delete', server }) : undefined}
      />

      {isAdmin && adminDialog?.mode === 'create' && (
        <ServerFormModal onClose={() => setAdminDialog(null)} onSaved={afterNodeChange} />
      )}
      {isAdmin && adminDialog?.mode === 'edit' && (
        <ServerFormModal server={adminDialog.server} onClose={() => setAdminDialog(null)} onSaved={afterNodeChange} />
      )}
      {isAdmin && adminDialog?.mode === 'delete' && (
        <DeleteServerModal server={adminDialog.server} onClose={() => setAdminDialog(null)} onDeleted={afterDelete} />
      )}

      <section aria-label={selected ? `Logs from ${selected}` : 'Logs from all servers'} className="min-w-0">
        <CardHeader
          title={selected ? `Logs from ${selected}` : 'Logs from all servers'}
          description="Masked customer data · click a transaction id to trace its hops"
          icon={ScrollText}
          actions={
            selected && (
              <Button variant="secondary" size="sm" icon={X} onClick={() => selectServer(null)}>
                Show all servers
              </Button>
            )
          }
        />
        <LogViewer
          logs={query.logs}
          totalItems={query.totalItems}
          totalPages={query.totalPages}
          currentPage={query.page}
          onPageChange={query.goToPage}
          filters={filters}
          onFilterChange={(k, v) => setFilters((f) => ({ ...f, [k]: v }))}
          onSelectTx={openTrace}
          loading={query.loading}
        />
      </section>
    </div>
  );
}
