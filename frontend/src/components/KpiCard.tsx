import type { LucideIcon } from 'lucide-react';

interface KpiCardProps {
  title: string;
  value: string | number;
  subtitle: string;
  icon: LucideIcon;
  tone?: 'teal' | 'navy' | 'amber' | 'red';
}

export function KpiCard({ title, value, subtitle, icon: Icon, tone = 'teal' }: KpiCardProps) {
  const iconStyles =
    tone === 'red'
      ? 'bg-red-50 text-red-600 border-red-100'
      : tone === 'amber'
        ? 'bg-amber-50 text-amber-600 border-amber-100'
        : tone === 'navy'
          ? 'bg-navy-50 text-navy-800 border-navy-100'
          : 'bg-teal-50 text-teal-700 border-teal-100';

  const accentBar =
    tone === 'red'
      ? 'bg-red-500'
      : tone === 'amber'
        ? 'bg-amber-500'
        : tone === 'navy'
          ? 'bg-navy-800'
          : 'bg-teal-600';

  return (
    <div className="relative overflow-hidden rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
      <div className={`absolute inset-x-0 top-0 h-1 ${accentBar}`} />
      <div className="flex items-start justify-between gap-3">
        <div>
          <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">{title}</p>
          <p className="mt-2 text-2xl font-bold text-navy-900 tabular-nums">{value}</p>
          <p className="mt-1 text-xs text-slate-500">{subtitle}</p>
        </div>
        <div className={`rounded-lg border p-2.5 ${iconStyles}`}>
          <Icon className="h-5 w-5" />
        </div>
      </div>
    </div>
  );
}
