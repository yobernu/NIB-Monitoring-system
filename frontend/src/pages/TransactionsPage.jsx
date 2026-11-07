import React from 'react';
import TransactionLedger from '../components/TransactionLedger';
import { PageHeader } from '../components/ui';
import { useWorkspace } from '../layout/AppLayout';

/** /transactions — correlated multi-hop transaction ledger. */
export default function TransactionsPage() {
  const { openTrace, viewCorrelatedLogs } = useWorkspace();
  return (
    <>
      <PageHeader description="Multi-hop payment journeys across SuperApp, ESB, EthSwitch and T24, with per-hop latency and failure points." />
      <TransactionLedger onSelectTx={openTrace} onViewLogs={viewCorrelatedLogs} />
    </>
  );
}
