import React from 'react';
import AlertsViewer from '../components/AlertsViewer';
import { useTelemetry } from '../state/TelemetryProvider';

/** /alerts — alert triage (ALERTS_MANAGE). */
export default function AlertsPage() {
  const { refreshAll } = useTelemetry();
  return <AlertsViewer onAlertUpdated={refreshAll} />;
}
