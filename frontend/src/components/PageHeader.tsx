import React from 'react';
import { LiveApiPill } from './StatusBadge';

interface PageHeaderProps {
  title: string;
  description: string;
  demoLabel?: string;
  actions?: React.ReactNode;
}

export function PageHeader({
  title,
  description,
  demoLabel = 'Live Backend API',
  actions,
}: PageHeaderProps) {
  return (
    <div className="mb-6 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
      <div>
        <div className="flex flex-wrap items-center gap-2.5">
          <h1 className="text-2xl font-bold tracking-tight text-navy-900">{title}</h1>
          <LiveApiPill label={demoLabel} />
        </div>
        <p className="mt-1 text-sm text-slate-600">{description}</p>
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}
