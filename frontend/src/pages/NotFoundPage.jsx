import React from 'react';
import { useNavigate } from 'react-router-dom';
import { Compass } from 'lucide-react';
import { Button, Card, EmptyState } from '../components/ui';

export default function NotFoundPage() {
  const navigate = useNavigate();
  return (
    <Card className="max-w-xl mx-auto mt-10">
      <EmptyState
        icon={Compass}
        title="Page not found"
        description="The page you are looking for does not exist or was moved."
        action={<Button onClick={() => navigate('/')}>Back to overview</Button>}
      />
    </Card>
  );
}
