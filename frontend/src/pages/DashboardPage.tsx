import {
  AlertTriangle,
  ArrowLeftRight,
  Boxes,
  Building2,
  Calculator,
  Clock,
  Pill,
  ShieldAlert,
} from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  ComposedChart,
  Legend,
  Line,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { useAlerts } from '../api/alerts';
import { useDashboardAnalytics } from '../api/analytics';
import { useScopedHospitals } from '../api/auth';
import { extractApiErrorMessage } from '../api/client';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { KpiCard } from '../components/KpiCard';
import { PageHeader } from '../components/PageHeader';
import { StatusBadge, toneForSeverity } from '../components/StatusBadge';

const HEALTH_COLORS: Record<string, string> = {
  HEALTHY: '#0D9488',
  LOW: '#D97706',
  CRITICAL: '#DC2626',
  EXPIRING: '#F59E0B',
};

export function DashboardPage() {
  const { user } = useDemoAuth();
  const isNetworkAdmin = user?.role === 'NETWORK_ADMIN';

  const [hospitalFilter, setHospitalFilter] = useState('ALL');
  const [daysWindow, setDaysWindow] = useState(14);
  const [categoryFilter, setCategoryFilter] = useState('ALL');

  const selectedHospitalId =
    isNetworkAdmin && hospitalFilter !== 'ALL' ? Number(hospitalFilter) : undefined;

  const { data: hospitals = [] } = useScopedHospitals(isNetworkAdmin);
  const { data: analytics, isLoading, isError, error } = useDashboardAnalytics({
    hospitalId: selectedHospitalId,
    days: daysWindow,
    category: categoryFilter,
  });
  const { data: openAlerts = [] } = useAlerts({
    hospitalId: selectedHospitalId,
    status: 'OPEN',
  });

  const actual = analytics?.actualMetrics;
  const est = analytics?.calculatedEstimates;

  return (
    <div>
      <PageHeader
        title="Supply Chain Command Center"
        description="Live inventory posture, daily consumption history, automated alerts, and clearly separated consumption estimates."
        demoLabel="Live Backend Connected (/api/v1/analytics/dashboard)"
        actions={
          <Link
            to="/alerts"
            className="inline-flex items-center gap-2 rounded-lg bg-navy-900 px-4 py-2 text-xs font-semibold text-white shadow-sm hover:bg-navy-800"
          >
            <AlertTriangle className="h-4 w-4 text-amber-400" />
            Review {actual?.openAlerts ?? 0} Open Alerts
          </Link>
        }
      />

      {/* Responsive Filter Controls */}
      <div className="mb-6 grid grid-cols-1 gap-3 rounded-xl border border-slate-200 bg-white p-4 shadow-sm sm:grid-cols-3">
        {isNetworkAdmin ? (
          <select
            aria-label="Filter dashboard by hospital"
            value={hospitalFilter}
            onChange={(e) => setHospitalFilter(e.target.value)}
            className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
          >
            <option value="ALL">All Network Hospitals</option>
            {hospitals.map((h) => (
              <option key={h.id} value={String(h.id)}>
                {h.name}
              </option>
            ))}
          </select>
        ) : (
          <div className="flex items-center rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs font-semibold text-navy-900">
            Hospital Scope: {user?.hospitalName}
          </div>
        )}

        <select
          aria-label="Filter dashboard by medicine category"
          value={categoryFilter}
          onChange={(e) => setCategoryFilter(e.target.value)}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value="ALL">All Medicine Categories</option>
          {(analytics?.availableCategories ?? []).map((cat) => (
            <option key={cat} value={cat}>
              {cat}
            </option>
          ))}
        </select>

        <select
          aria-label="Select consumption window days"
          value={daysWindow}
          onChange={(e) => setDaysWindow(Number(e.target.value))}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value={7}>Last 7 Days Window</option>
          <option value={14}>Last 14 Days Window</option>
          <option value={30}>Last 30 Days Window</option>
        </select>
      </div>

      {isError && (
        <div className="mb-5 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          {extractApiErrorMessage(error)}
        </div>
      )}

      {/* Section 1: Actual Inventory & Operational Records */}
      <div className="mb-2 flex items-center gap-2">
        <h2 className="text-xs font-bold uppercase tracking-wider text-navy-900">
          Actual Inventory &amp; Network Records
        </h2>
        <StatusBadge label="Direct DB Facts" tone="teal" />
      </div>
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <KpiCard
          title="Total Hospitals"
          value={isLoading ? '...' : (actual?.totalHospitals ?? 0)}
          subtitle="Active hospitals in caller scope"
          icon={Building2}
          tone="navy"
        />
        <KpiCard
          title="Total Medicines"
          value={isLoading ? '...' : (actual?.totalMedicines ?? 0)}
          subtitle={categoryFilter === 'ALL' ? 'Active catalog SKUs' : `Filtered: ${categoryFilter}`}
          icon={Pill}
          tone="teal"
        />
        <KpiCard
          title="Total Available Stock"
          value={isLoading ? '...' : (actual?.totalAvailableStock ?? 0).toLocaleString()}
          subtitle="Non-expired active batch units"
          icon={Boxes}
          tone="teal"
        />
        <KpiCard
          title="Low-Stock Medicines"
          value={isLoading ? '...' : (actual?.lowStockMedicines ?? 0)}
          subtitle="Below safety stock threshold"
          icon={ShieldAlert}
          tone={(actual?.lowStockMedicines ?? 0) > 0 ? 'red' : 'teal'}
        />
        <KpiCard
          title="Expiring Batches"
          value={isLoading ? '...' : (actual?.expiringBatches ?? 0)}
          subtitle={`Within ${actual?.expiringThresholdDays ?? 45}d · Expired: ${actual?.expiredBatches ?? 0}`}
          icon={Clock}
          tone={(actual?.expiringBatches ?? 0) > 0 ? 'amber' : 'teal'}
        />
        <KpiCard
          title="Open Alerts"
          value={isLoading ? '...' : (actual?.openAlerts ?? 0)}
          subtitle="Unacknowledged active warnings"
          icon={AlertTriangle}
          tone={(actual?.openAlerts ?? 0) > 0 ? 'red' : 'teal'}
        />
        <KpiCard
          title="Pending Transfer Requests"
          value={isLoading ? '...' : (actual?.pendingTransferRequests ?? 0)}
          subtitle={
            actual?.transfersModuleActive
              ? 'Awaiting donor hospital approval'
              : 'Transfers module pending Phase 4'
          }
          icon={ArrowLeftRight}
          tone="navy"
        />
      </div>

      {/* Section 2: Calculated Estimates (Explicitly Separated) */}
      <div className="mt-6 rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex items-center gap-2">
            <Calculator className="h-4 w-4 text-navy-800" />
            <h2 className="text-sm font-bold text-navy-900">Calculated Consumption Estimates</h2>
            <StatusBadge label="Calculated Estimate (Not Actual Inventory)" tone="slate" />
          </div>
          <span className="text-xs text-slate-500">{est?.methodologyNote}</span>
        </div>

        <div className="mt-4 grid grid-cols-1 gap-4 sm:grid-cols-3">
          <div className="rounded-lg border border-slate-200 bg-slate-50 p-3.5">
            <p className="text-xs font-medium text-slate-500">Estimated Daily Burn Rate</p>
            <p className="mt-1 text-xl font-bold text-navy-900 tabular-nums">
              {est ? `${est.estimatedDailyBurnRate.toFixed(2)} units/day` : '...'}
            </p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-slate-50 p-3.5">
            <p className="text-xs font-medium text-slate-500">Estimated Network Days of Cover</p>
            <p className="mt-1 text-xl font-bold text-teal-700 tabular-nums">
              {est?.estimatedDaysOfCover !== null && est?.estimatedDaysOfCover !== undefined
                ? `${est.estimatedDaysOfCover.toFixed(1)} days`
                : 'No Recent Demand'}
            </p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-slate-50 p-3.5">
            <p className="text-xs font-medium text-slate-500">
              Estimated Stockout Risk (&le; {est?.stockoutRiskThresholdDays ?? 5}d)
            </p>
            <p
              className={`mt-1 text-xl font-bold tabular-nums ${
                (est?.stockoutRiskMedicinesCount ?? 0) > 0 ? 'text-amber-700' : 'text-teal-700'
              }`}
            >
              {est?.stockoutRiskMedicinesCount ?? 0} SKU(s)
            </p>
          </div>
        </div>
      </div>

      {/* Section 3: Charts */}
      <div className="mt-6 grid grid-cols-1 gap-6 lg:grid-cols-3">
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm lg:col-span-2">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-base font-bold text-navy-900">
                Actual Daily Consumption vs. Calculated Mean Estimate
              </h2>
              <p className="text-xs text-slate-500">
                Bars = Actual logged daily_consumptions · Dashed line = Calculated {daysWindow}-day average estimate
              </p>
            </div>
            <StatusBadge label={`Last ${daysWindow}d`} tone="navy" />
          </div>
          <div className="h-64 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <ComposedChart
                data={analytics?.consumptionTrend ?? []}
                margin={{ top: 10, right: 16, left: -12, bottom: 0 }}
              >
                <CartesianGrid strokeDasharray="3 3" stroke="#E2E8F0" />
                <XAxis dataKey="label" tick={{ fontSize: 11, fill: '#64748B' }} />
                <YAxis tick={{ fontSize: 11, fill: '#64748B' }} />
                <Tooltip />
                <Legend wrapperStyle={{ fontSize: 12 }} />
                <Bar
                  dataKey="actualConsumedQty"
                  name="Actual Consumed (Recorded)"
                  fill="#0B1F3A"
                  radius={[4, 4, 0, 0]}
                />
                <Line
                  type="monotone"
                  dataKey="estimatedDailyAverage"
                  name="Calculated Mean Estimate"
                  stroke="#0D9488"
                  strokeWidth={2.5}
                  strokeDasharray="6 4"
                  dot={false}
                />
              </ComposedChart>
            </ResponsiveContainer>
          </div>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="mb-4">
            <h2 className="text-base font-bold text-navy-900">Actual SKU &amp; Batch Posture</h2>
            <p className="text-xs text-slate-500">Live counts from inventory_batches</p>
          </div>
          <div className="h-64 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart
                data={analytics?.stockHealthBreakdown ?? []}
                margin={{ top: 10, right: 10, left: -20, bottom: 4 }}
              >
                <CartesianGrid strokeDasharray="3 3" stroke="#E2E8F0" />
                <XAxis
                  dataKey="bucket"
                  interval={0}
                  tickFormatter={(v: string) => v.replace(' Batches', '').replace(' SKUs', '')}
                  tick={{ fontSize: 11, fill: '#64748B' }}
                />
                <YAxis allowDecimals={false} tick={{ fontSize: 11, fill: '#64748B' }} />
                <Tooltip />
                <Bar dataKey="count" name="Count" radius={[6, 6, 0, 0]}>
                  {(analytics?.stockHealthBreakdown ?? []).map((entry) => (
                    <Cell key={entry.bucket} fill={HEALTH_COLORS[entry.kind] ?? '#0D9488'} />
                  ))}
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          </div>
        </div>
      </div>

      {/* Section 4: Hospital Comparison & Live Open Alerts */}
      <div className="mt-6 grid grid-cols-1 gap-6 lg:grid-cols-2">
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="mb-4 flex items-center justify-between">
            <div>
              <h2 className="text-base font-bold text-navy-900">Stock &amp; Expiry Exposure by Hospital</h2>
              <p className="text-xs text-slate-500">Hospital-isolated non-expired vs. expiring/expired quantities</p>
            </div>
            <StatusBadge label="Actual Stock" tone="teal" />
          </div>
          <div className="h-64 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart
                data={analytics?.hospitalStockSeries ?? []}
                margin={{ top: 10, right: 16, left: -12, bottom: 4 }}
              >
                <CartesianGrid strokeDasharray="3 3" stroke="#E2E8F0" />
                <XAxis
                  dataKey="hospitalName"
                  interval={0}
                  tickFormatter={(v: string) =>
                    v.replace(' Hospital', '').replace(' Center', '').replace(' Hub', '')
                  }
                  tick={{ fontSize: 11, fill: '#64748B' }}
                />
                <YAxis tick={{ fontSize: 11, fill: '#64748B' }} />
                <Tooltip />
                <Legend wrapperStyle={{ fontSize: 12 }} />
                <Bar dataKey="usableStock" name="Usable Stock" fill="#0D9488" radius={[4, 4, 0, 0]} />
                <Bar dataKey="expiringSoonStock" name="Expiring Soon" fill="#D97706" radius={[4, 4, 0, 0]} />
                <Bar dataKey="expiredStock" name="Expired" fill="#DC2626" radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </div>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="text-base font-bold text-navy-900">Active Open Alerts</h2>
            <Link to="/alerts" className="text-xs font-semibold text-teal-700 hover:underline">
              Manage all alerts
            </Link>
          </div>
          <div className="space-y-3">
            {openAlerts.length === 0 ? (
              <p className="py-8 text-center text-xs text-slate-500">No open alerts in current scope.</p>
            ) : (
              openAlerts.slice(0, 4).map((alert) => (
                <div key={alert.id} className="rounded-lg border border-slate-200 p-3.5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-navy-900">{alert.hospitalName}</span>
                    <div className="flex items-center gap-1.5">
                      <StatusBadge
                        label={alert.calculatedEstimate ? 'Estimate' : 'Actual'}
                        tone={alert.calculatedEstimate ? 'slate' : 'navy'}
                      />
                      <StatusBadge label={alert.severity} tone={toneForSeverity(alert.severity)} dot />
                    </div>
                  </div>
                  <p className="mt-1 text-sm font-semibold text-slate-900">{alert.title}</p>
                  <p className="mt-0.5 text-xs text-slate-600">{alert.message}</p>
                </div>
              ))
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
