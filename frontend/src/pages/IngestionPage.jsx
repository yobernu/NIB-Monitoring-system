import React, { useState } from 'react';
import WatcherStatusPanel from '../components/ingestion/WatcherStatusPanel';
import IngestionJobsTable, { EMPTY_JOB_FILTERS } from '../components/ingestion/IngestionJobsTable';
import { PageHeader } from '../components/ui';
import { useTelemetry } from '../state/TelemetryProvider';

/** /ingestion — the folder data path and uploads: what arrived, what was stored, what needs attention (SERVERS_MANAGE). */
export default function IngestionPage() {
  const { servers, refreshAll } = useTelemetry();
  const [filters, setFilters] = useState({ ...EMPTY_JOB_FILTERS });
  const [statusKey, setStatusKey] = useState(0);
  const nodes = (Array.isArray(servers) ? servers : []).map((s) => s?.name).filter(Boolean);

  return (
    <div className="space-y-6">
      <PageHeader
        title="Ingestion"
        description="Log files delivered to the watch folders and uploaded by operators. Select a node to see its jobs; failed and rejected files can be retried."
      />
      <WatcherStatusPanel refreshKey={statusKey} onSelectNode={(name) => setFilters({ ...EMPTY_JOB_FILTERS, serverName: name })} />
      <IngestionJobsTable
        filters={filters}
        onFiltersChange={setFilters}
        nodes={nodes}
        onChanged={() => {
          setStatusKey((k) => k + 1);
          refreshAll();
        }}
      />
    </div>
  );
}
