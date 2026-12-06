import { BarChart3, CheckCircle2, FileSpreadsheet, PackageCheck, ShieldCheck, Truck } from 'lucide-react';
import { useState } from 'react';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { useReportsAnalytics } from '../api/analytics';
import { useScopedHospitals } from '../api/auth';
import { extractApiErrorMessage } from '../api/client';
import { useStockMovements } from '../api/ledger';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { KpiCard } from '../components/KpiCard';
import { PageHeader } from '../components/PageHeader';
import { StatusBadge } from '../components/StatusBadge';
import type { MovementType } from '../types/mediflow';

const MOVEMENT_FILTERS: Array<MovementType | 'ALL'> = [
  'ALL',
  'OPENING_STOCK',
  'PURCHASE_RECEIPT',
  'CONSUMPTION',
  'ADJUSTMENT',
  'TRANSFER_DISPATCH_OUT',
  'TRANSFER_RECEIPT_IN',
  'EXPIRED_WRITE_OFF',
];

export function ReportsPage() {
  const { user } = useDemoAuth();
  const isNetworkAdmin = user?.role === 'NETWORK_ADMIN';
  const [selectedHospitalId, setSelectedHospitalId] = useState<string>('');
  const [movementFilter, setMovementFilter] = useState<MovementType | 'ALL'>('ALL');

  const hospitalIdParam = isNetworkAdmin && selectedHospitalId ? Number(selectedHospitalId) : undefined;

  const { data: hospitals = [] } = useScopedHospitals(isNetworkAdmin);
  const {
    data: reports,
    isLoading: reportsLoading,
    isError: reportsError,
    error: reportsErrObj,
  } = useReportsAnalytics(hospitalIdParam);
  const {
    data: movements = [],
    isLoading: ledgerLoading,
    isError: ledgerError,
    error: ledgerErrObj,
  } = useStockMovements({
    hospitalId: hospitalIdParam,
    movementType: movementFilter === 'ALL' ? undefined : movementFilter,
  });

  return (
    <div>
      <PageHeader
        title="Reports & Immutable Stock Ledger"
        description="Live redistribution volumes, near-expiry units rescued, and hospital-isolated immutable stock_movements audit history."
        demoLabel="Live /api/v1/analytics/reports & /ledger"
        actions={
          isNetworkAdmin ? (
            <select
              aria-label="Filter reports by hospital"
              value={selectedHospitalId}
              onChange={(e) => setSelectedHospitalId(e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs font-semibold text-navy-900"
            >
              <option value="">All Network Hospitals</option>
              {hospitals.map((h) => (
                <option key={h.id} value={String(h.id)}>
                  {h.name}
                </option>
              ))}
            </select>
          ) : (
            <div className="inline-flex items-center gap-1.5 rounded-lg border border-teal-200 bg-teal-50 px-3 py-1.5 text-xs font-semibold text-teal-800">
              <ShieldCheck className="h-3.5 w-3.5" />
              Scoped: {user?.hospitalName}
            </div>
          )
        }
      />

      {reportsError && (
        <div className="mb-4 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          {extractApiErrorMessage(reportsErrObj)}
        </div>
      )}

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <KpiCard
          title="Units Dispatched"
          value={reportsLoading ? '...' : (reports?.totalUnitsDispatched ?? 0).toLocaleString()}
          subtitle={`${reports?.totalTransfersCount ?? 0} total transfer records`}
          icon={Truck}
          tone="navy"
        />
        <KpiCard
          title="Units Verified & Received"
          value={reportsLoading ? '...' : (reports?.totalUnitsReceived ?? 0).toLocaleString()}
          subtitle={`${reports?.completedTransfersCount ?? 0} completed · ${reports?.inTransitTransfersCount ?? 0} in transit`}
          icon={PackageCheck}
          tone="teal"
        />
        <KpiCard
          title="Near-Expiry Units Rescued"
          value={reportsLoading ? '...' : (reports?.nearExpiryUnitsRescued ?? 0).toLocaleString()}
          subtitle="FEFO-allocated batches rescued within shelf-life window"
          icon={CheckCircle2}
          tone="teal"
        />
        <KpiCard
          title="Live Ledger Movements"
          value={reportsLoading ? '...' : (reports?.totalStockMovements ?? movements.length).toLocaleString()}
          subtitle="Immutable records in stock_movements"
          icon={BarChart3}
          tone="navy"
        />
      </div>

      <div className="mt-6 grid grid-cols-1 gap-6 lg:grid-cols-2">
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="mb-4 flex items-center justify-between">
            <div>
              <h2 className="text-base font-bold text-navy-900">Hospital Transfer Volume &amp; Expiry Rescue</h2>
              <p className="text-xs text-slate-500">
                Real sent, received, and near-expiry rescued units calculated from live transfers
              </p>
            </div>
            <StatusBadge label="Live Transfers" tone="teal" />
          </div>
          <div className="h-64 w-full">
            {reportsLoading ? (
              <div className="flex h-full items-center justify-center text-xs text-slate-500">
                Loading hospital transfer metrics...
              </div>
            ) : !reports || reports.hospitalTransferSummary.length === 0 ? (
              <div className="flex h-full items-center justify-center text-xs text-slate-500">
                No dispatched or received transfer volume recorded in this scope yet.
              </div>
            ) : (
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={reports.hospitalTransferSummary} margin={{ top: 10, right: 16, left: -12, bottom: 0 }}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#E2E8F0" />
                  <XAxis dataKey="hospitalName" tick={{ fontSize: 10, fill: '#64748B' }} />
                  <YAxis tick={{ fontSize: 11, fill: '#64748B' }} />
                  <Tooltip />
                  <Legend wrapperStyle={{ fontSize: 12 }} />
                  <Bar dataKey="sentUnits" name="Units Sent" fill="#0B1F3A" radius={[4, 4, 0, 0]} />
                  <Bar dataKey="receivedUnits" name="Units Received" fill="#0D9488" radius={[4, 4, 0, 0]} />
                  <Bar dataKey="nearExpiryRescued" name="Near-Expiry Rescued" fill="#F59E0B" radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            )}
          </div>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="mb-4 flex items-center justify-between">
            <div>
              <h2 className="text-base font-bold text-navy-900">Ledger Activity by Movement Type</h2>
              <p className="text-xs text-slate-500">Count of immutable stock_movements transactions</p>
            </div>
            <StatusBadge label="Live Ledger" tone="navy" />
          </div>
          <div className="h-64 w-full">
            {reportsLoading ? (
              <div className="flex h-full items-center justify-center text-xs text-slate-500">
                Loading movement breakdown...
              </div>
            ) : !reports || reports.movementBreakdown.length === 0 ? (
              <div className="flex h-full items-center justify-center text-xs text-slate-500">
                No stock ledger transactions found.
              </div>
            ) : (
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={reports.movementBreakdown} margin={{ top: 10, right: 16, left: -12, bottom: 18 }}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#E2E8F0" />
                  <XAxis
                    dataKey="movementType"
                    interval={0}
                    tick={{ fontSize: 9, fill: '#64748B' }}
                    tickFormatter={(val: string) =>
                      val
                        .replace('TRANSFER_DISPATCH_OUT', 'DISPATCH_OUT')
                        .replace('TRANSFER_RECEIPT_IN', 'RECEIPT_IN')
                        .replace('PURCHASE_RECEIPT', 'PURCHASE')
                        .replace('OPENING_STOCK', 'OPENING')
                    }
                  />
                  <YAxis tick={{ fontSize: 11, fill: '#64748B' }} />
                  <Tooltip />
                  <Legend wrapperStyle={{ fontSize: 12 }} />
                  <Bar dataKey="entryCount" name="Ledger Entries" fill="#0D9488" radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            )}
          </div>
        </div>
      </div>

      <div className="mt-6 overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 px-5 py-3.5">
          <div className="flex items-center gap-2">
            <FileSpreadsheet className="h-4 w-4 text-teal-700" />
            <h3 className="text-sm font-bold text-navy-900">Live Immutable Stock Movement Ledger</h3>
          </div>
          <select
            aria-label="Filter ledger by movement type"
            value={movementFilter}
            onChange={(e) => setMovementFilter(e.target.value as MovementType | 'ALL')}
            className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-navy-900"
          >
            {MOVEMENT_FILTERS.map((type) => (
              <option key={type} value={type}>
                {type === 'ALL' ? 'All Movement Types' : type}
              </option>
            ))}
          </select>
        </div>

        {ledgerError && (
          <div className="m-4 rounded-lg border border-red-200 bg-red-50 p-3 text-xs text-red-700">
            {extractApiErrorMessage(ledgerErrObj)}
          </div>
        )}

        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-3 font-semibold">Hospital</th>
                <th className="px-4 py-3 font-semibold">Medicine &amp; Batch</th>
                <th className="px-4 py-3 font-semibold">Movement Type</th>
                <th className="px-4 py-3 text-right font-semibold">Delta</th>
                <th className="px-4 py-3 text-right font-semibold">Balance After</th>
                <th className="px-4 py-3 font-semibold">Reference / Actor</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {ledgerLoading ? (
                <tr>
                  <td colSpan={6} className="px-4 py-6 text-center text-sm text-slate-500">
                    Loading live ledger movements...
                  </td>
                </tr>
              ) : movements.length === 0 ? (
                <tr>
                  <td colSpan={6} className="px-4 py-6 text-center text-sm text-slate-500">
                    No ledger movements match the active filters.
                  </td>
                </tr>
              ) : (
                movements.map((m) => (
                  <tr key={m.id} className="hover:bg-slate-50">
                    <td className="px-4 py-3.5 text-xs font-semibold text-navy-900">{m.hospitalName}</td>
                    <td className="px-4 py-3.5 text-xs">
                      <p className="font-semibold text-navy-900">{m.medicineName}</p>
                      <p className="font-mono text-slate-500">{m.batchNumber}</p>
                    </td>
                    <td className="px-4 py-3.5">
                      <StatusBadge label={m.movementType} tone={m.quantityDelta > 0 ? 'teal' : 'navy'} />
                    </td>
                    <td
                      className={`px-4 py-3.5 text-right font-bold tabular-nums ${
                        m.quantityDelta > 0 ? 'text-teal-700' : 'text-red-700'
                      }`}
                    >
                      {m.quantityDelta > 0 ? `+${m.quantityDelta}` : m.quantityDelta}
                    </td>
                    <td className="px-4 py-3.5 text-right font-semibold text-slate-700 tabular-nums">
                      {m.balanceAfter}
                    </td>
                    <td className="px-4 py-3.5 text-xs text-slate-600">
                      {m.referenceCode ?? m.referenceType} &middot; {m.performedByName}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
