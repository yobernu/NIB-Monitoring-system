import React from 'react';
import { Badge } from '../ui';

const ROLE_TONES = { ROLE_ADMIN: 'primary', ROLE_OPERATOR: 'info', ROLE_AUDITOR: 'success', ROLE_SUPPORT: 'accent' };

export default function RoleBadge({ role }) {
  return <Badge tone={ROLE_TONES[role] || 'neutral'}>{role.replace(/^ROLE_/, '')}</Badge>;
}
