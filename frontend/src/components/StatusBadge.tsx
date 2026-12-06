import React from 'react';

type BadgeTone = 'teal' | 'navy' | 'slate' | 'amber' | 'red';

const TONE_CLASSES: Record<BadgeTone, string> = {
  teal: 'bg-teal-50 text-teal-700 border-teal-200',
  navy: 'bg-navy-50 text-navy-800 border-navy-100',
  slate: 'bg-slate-100 text-slate-700 border-slate-200',
  amber: 'bg-amber-50 text-amber-800 border-amber-200',
  red: 'bg-red-50 text-red-700 border-red-200',
};

export function StatusBadge({
  label,
  tone = 'slate',
  dot = false,
}: {
  label: string;
  tone?: BadgeTone;
  dot?: boolean;
}) {
  const dotColor =
    tone === 'red'
      ? 'bg-red-500'
      : tone === 'amber'
        ? 'bg-amber-500'
        : tone === 'teal'
          ? 'bg-teal-600'
          : tone === 'navy'
            ? 'bg-navy-700'
            : 'bg-slate-500';

  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-medium tracking-tight ${TONE_CLASSES[tone]}`}
    >
      {dot && <span className={`h-1.5 w-1.5 rounded-full ${dotColor}`} />}
      {label}
    </span>
  );
}

export function toneForSeverity(severity: string): BadgeTone {
  switch (severity) {
    case 'CRITICAL':
    case 'EXPIRED':
    case 'EXPIRED_BATCH':
    case 'CRITICAL_INVENTORY':
    case 'REJECTED':
    case 'EMERGENCY':
      return 'red';
    case 'HIGH':
    case 'MEDIUM':
    case 'EXPIRING_SOON':
    case 'EXPIRY_RISK':
    case 'LOW_STOCK':
    case 'STOCKOUT_RISK':
    case 'SHORTAGE_CRITICAL':
    case 'REQUESTED':
    case 'COLD_CHAIN':
      return severity === 'SHORTAGE_CRITICAL' ? 'red' : 'amber';
    case 'ACKNOWLEDGED':
    case 'SUGGESTED':
      return 'navy';
    case 'PARTIALLY_RECEIVED':
      return 'amber';
    case 'ACTIVE':
    case 'HEALTHY':
    case 'RECEIVED':
    case 'DISPATCHED':
    case 'APPROVED':
    case 'CONVERTED':
    case 'RESOLVED':
    case 'AMBIENT':
      return 'teal';
    default:
      return 'slate';
  }
}

export function toneForConfidence(confidence: string): BadgeTone {
  switch (confidence) {
    case 'HIGH':
      return 'teal';
    case 'MEDIUM':
      return 'navy';
    case 'LOW':
      return 'amber';
    case 'UNAVAILABLE':
    default:
      return 'slate';
  }
}

export function LiveApiPill({ label = 'Live Spring Boot API' }: { label?: string }) {
  return (
    <span className="inline-flex items-center gap-1.5 rounded-md border border-navy-100 bg-navy-50 px-2.5 py-1 text-xs font-medium text-navy-800">
      <span className="h-1.5 w-1.5 rounded-full bg-teal-600" />
      {label}
    </span>
  );
}

export const ReactUnusedGuard: React.FC = () => null;
