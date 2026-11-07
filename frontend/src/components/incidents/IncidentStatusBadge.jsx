import React from 'react';
import { Badge } from '../ui';
import { STATUS_LABELS, STATUS_TONES } from './incidentModel';

/** Incident lifecycle status pill (OPEN / INVESTIGATING / RESOLVED / CLOSED). */
export default function IncidentStatusBadge({ status }) {
  const value = (status || 'OPEN').toUpperCase();
  return (
    <Badge tone={STATUS_TONES[value] || 'neutral'} dot>
      {STATUS_LABELS[value] || value}
    </Badge>
  );
}
