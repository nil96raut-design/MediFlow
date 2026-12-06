import { Building2, Mail, MapPin, Phone, Search, ShieldCheck } from 'lucide-react';
import { useState } from 'react';
import { useHospitalOverview } from '../api/auth';
import { extractApiErrorMessage } from '../api/client';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { PageHeader } from '../components/PageHeader';
import { StatusBadge } from '../components/StatusBadge';

export function HospitalsPage() {
  const { user } = useDemoAuth();
  const [search, setSearch] = useState('');
  const [stateFilter, setStateFilter] = useState('ALL');

  const { data: hospitals = [], isLoading, isError, error } = useHospitalOverview();

  const states = ['ALL', ...Array.from(new Set(hospitals.map((h) => h.state)))];
  const filtered = hospitals.filter((h) => {
    const q = search.trim().toLowerCase();
    const matchesSearch =
      !q ||
      h.name.toLowerCase().includes(q) ||
      h.city.toLowerCase().includes(q) ||
      h.hospitalCode.toLowerCase().includes(q);
    const matchesState = stateFilter === 'ALL' || h.state === stateFilter;
    return matchesSearch && matchesState;
  });

  const isNetworkAdmin = user?.role === 'NETWORK_ADMIN';

  return (
    <div>
      <PageHeader
        title="Hospital Network Directory"
        description="Live facility operational status, active batch capacity, critical stock pressure, and calculated readiness scores."
        demoLabel="Live /api/v1/hospitals/overview"
      />

      <div className="mb-5 flex items-center gap-2.5 rounded-xl border border-teal-200 bg-teal-50/70 px-4 py-3 text-xs text-teal-900">
        <ShieldCheck className="h-4 w-4 shrink-0 text-teal-700" />
        {isNetworkAdmin ? (
          <span>
            <span className="font-semibold">Network Admin Scope:</span> Viewing live inventory health across all{' '}
            {hospitals.length} participating facilities.
          </span>
        ) : (
          <span>
            <span className="font-semibold">Hospital Isolation Active:</span> Showing facility metrics restricted to{' '}
            <span className="font-semibold">{user?.hospitalName}</span> ({user?.hospitalCode}).
          </span>
        )}
      </div>

      <div className="mb-6 flex flex-wrap items-center gap-3 rounded-xl border border-slate-200 bg-white p-4 shadow-sm">
        <div className="relative flex-1 min-w-[220px]">
          <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search hospital name, code, or city..."
            className="w-full rounded-lg border border-slate-200 py-2 pl-9 pr-3 text-sm text-navy-900 focus:border-teal-500 focus:outline-none"
          />
        </div>
        <select
          aria-label="Filter by state"
          value={stateFilter}
          onChange={(e) => setStateFilter(e.target.value)}
          className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-500 focus:outline-none"
        >
          {states.map((st) => (
            <option key={st} value={st}>
              {st === 'ALL' ? 'All States' : st}
            </option>
          ))}
        </select>
      </div>

      {isError && (
        <div className="mb-6 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-800">
          {extractApiErrorMessage(error)}
        </div>
      )}

      {isLoading ? (
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
          {[1, 2].map((skeleton) => (
            <div
              key={skeleton}
              className="h-52 animate-pulse rounded-xl border border-slate-200 bg-white p-5 shadow-sm"
            />
          ))}
        </div>
      ) : filtered.length === 0 ? (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          No hospitals match your current filter.
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
          {filtered.map((h) => (
            <div
              key={h.id}
              data-testid={`hospital-card-${h.hospitalCode}`}
              className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm transition hover:shadow-md"
            >
              <div className="flex items-start justify-between gap-3">
                <div className="flex items-start gap-3">
                  <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-navy-900 text-teal-300">
                    <Building2 className="h-5 w-5" />
                  </div>
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <h2 className="text-base font-bold text-navy-900">{h.name}</h2>
                      <StatusBadge label={h.hospitalCode} tone="navy" />
                      <StatusBadge label={h.active ? 'ACTIVE' : 'INACTIVE'} tone={h.active ? 'teal' : 'slate'} />
                    </div>
                    <p className="mt-0.5 flex items-center gap-1 text-xs text-slate-500">
                      <MapPin className="h-3.5 w-3.5" />
                      {h.city}, {h.state} ({h.latitude.toFixed(4)}, {h.longitude.toFixed(4)})
                    </p>
                  </div>
                </div>

                <div className="text-right">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
                    Health Score
                  </p>
                  <p
                    className={`text-xl font-bold tabular-nums ${
                      h.healthScore >= 80
                        ? 'text-teal-700'
                        : h.healthScore >= 60
                          ? 'text-amber-600'
                          : 'text-red-600'
                    }`}
                  >
                    {h.healthScore}%
                  </p>
                </div>
              </div>

              <div className="mt-4 grid grid-cols-4 gap-2 rounded-lg bg-slate-50 p-3">
                <div>
                  <p className="text-[11px] font-medium text-slate-500">Usable Stock</p>
                  <p className="text-sm font-bold text-navy-900 tabular-nums">
                    {h.usableStockUnits.toLocaleString()}
                  </p>
                </div>
                <div>
                  <p className="text-[11px] font-medium text-slate-500">Active Batches</p>
                  <p className="text-sm font-bold text-navy-900 tabular-nums">{h.activeBatchesCount}</p>
                </div>
                <div>
                  <p className="text-[11px] font-medium text-slate-500">Critical Alerts</p>
                  <p
                    className={`text-sm font-bold tabular-nums ${
                      h.criticalCount > 0 ? 'text-red-600' : 'text-teal-700'
                    }`}
                  >
                    {h.criticalCount}
                  </p>
                </div>
                <div>
                  <p className="text-[11px] font-medium text-slate-500">Expiring Soon</p>
                  <p
                    className={`text-sm font-bold tabular-nums ${
                      h.expiringSoonCount > 0 ? 'text-amber-600' : 'text-slate-700'
                    }`}
                  >
                    {h.expiringSoonCount}
                  </p>
                </div>
              </div>

              <div className="mt-4 flex flex-wrap items-center justify-between gap-2 border-t border-slate-100 pt-3 text-xs text-slate-600">
                <span className="flex items-center gap-1.5">
                  <Phone className="h-3.5 w-3.5 text-slate-400" />
                  {h.contactPhone ?? 'N/A'}
                </span>
                <span className="flex items-center gap-1.5">
                  <Mail className="h-3.5 w-3.5 text-slate-400" />
                  {h.contactEmail ?? 'N/A'}
                </span>
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
