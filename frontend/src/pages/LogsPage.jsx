import React, { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import LogViewer from '../components/LogViewer';
import { PageHeader } from '../components/ui';
import { useLogQuery, DEFAULT_LOG_FILTERS } from '../hooks/useLogQuery';
import { useWorkspace } from '../layout/AppLayout';

/** /logs — full log explorer. `?search=` (global search, "view correlated logs") pre-fills the search filter. */
export default function LogsPage() {
  const [params, setParams] = useSearchParams();
  const urlSearch = params.get('search') || '';
  const [filters, setFilters] = useState({ ...DEFAULT_LOG_FILTERS, search: urlSearch });
  const { openTrace } = useWorkspace();

  useEffect(() => {
    setFilters((f) => (f.search === urlSearch ? f : { ...f, search: urlSearch }));
  }, [urlSearch]);

  const query = useLogQuery(filters);

  const onFilterChange = (key, value) => {
    setFilters((f) => ({ ...f, [key]: value }));
    if (key === 'search') {
      const next = new URLSearchParams(params);
      if (value) next.set('search', value);
      else next.delete('search');
      setParams(next, { replace: true });
    }
  };

  return (
    <>
      <PageHeader description="Search, filter and export banking logs across all nodes. Customer data is masked; unmasking is audited." />
      <LogViewer
        logs={query.logs}
        totalItems={query.totalItems}
        totalPages={query.totalPages}
        totalCapped={query.totalCapped}
        currentPage={query.page}
        onPageChange={query.goToPage}
        filters={filters}
        onFilterChange={onFilterChange}
        onSelectTx={openTrace}
        loading={query.loading}
        error={query.error}
        onRetry={query.reload}
      />
    </>
  );
}
