import React from 'react';
import { ShieldOff } from 'lucide-react';
import { Card, EmptyState } from '../components/ui';

export default function NoAccessPage() {
  return (
    <Card role="alert" className="max-w-xl mx-auto mt-10">
      <EmptyState
        icon={ShieldOff}
        title="No console access"
        description="Your account has no monitoring permissions assigned. Contact a system administrator."
      />
    </Card>
  );
}
