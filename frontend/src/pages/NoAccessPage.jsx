import React from 'react';
import { Link } from 'react-router-dom';
import { ShieldOff } from 'lucide-react';
import { Card, EmptyState } from '../components/ui';

/**
 * Shown for a page outside the user's permissions (e.g. a typed or bookmarked URL), and when the account has no
 * monitoring permission at all. Nothing of the page is loaded.
 */
export default function NoAccessPage({ pageTitle = null, homePath = null, homeTitle = null }) {
  return (
    <Card role="alert" className="max-w-xl mx-auto mt-10">
      <EmptyState
        icon={ShieldOff}
        title={pageTitle ? 'No access' : 'No console access'}
        description={
          pageTitle
            ? `Your role does not include access to ${pageTitle}. Ask a system administrator if you need it.`
            : 'Your account has no monitoring permissions assigned. Contact a system administrator.'
        }
        action={homePath ? <Link to={homePath} className="text-sm font-medium text-primary hover:underline">Go to {homeTitle || 'your start page'}</Link> : null}
      />
    </Card>
  );
}
