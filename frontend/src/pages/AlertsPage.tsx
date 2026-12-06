import { AlertTriangle, Check, RefreshCw, X } from 'lucide-react';
import { useState } from 'react';
import { useAcknowledgeAlert, useAlerts, useEvaluateAlerts } from '../api/alerts';
import { useScopedHospitals } from '../api/auth';
import { extractApiErrorMessage } from '../api/client';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { PageHeader } from '../components/PageHeader';
import { StatusBadge, toneForSeverity } from '../components/StatusBadge';
import type { AlertSeverity, AlertStatus, AlertType } from '../types/mediflow';

export function AlertsPage() {
  const { user } = useDemoAuth();
  const isNetworkAdmin = user?.role === 'NETWORK_ADMIN';
  const canMutate = user?.role !== 'ANALYST';

  const [hospitalFilter, setHospitalFilter] = useState('ALL');
  const [statusFilter, setStatusFilter] = useState<AlertStatus | 'ALL'>('OPEN');
  const [severityFilter, setSeverityFilter] = useState<AlertSeverity | 'ALL'>('ALL');
  const [typeFilter, setTypeFilter] = useState<AlertType | 'ALL'>('ALL');
  const [scanBanner, setScanBanner] = useState<string | null>(null);

  const selectedHospitalId =
    isNetworkAdmin && hospitalFilter !== 'ALL' ? Number(hospitalFilter) : undefined;

  const { data: hospitals = [] } = useScopedHospitals(isNetworkAdmin);
  const { data: alerts = [], isLoading, isError, error } = useAlerts({
    hospitalId: selectedHospitalId,
    status: statusFilter,
    severity: severityFilter,
    alertType: typeFilter,
  });

  const ackMutation = useAcknowledgeAlert();
  const evaluateMutation = useEvaluateAlerts();

  const handleEvaluate = async () => {
    setScanBanner(null);
    try {
      const summary = await evaluateMutation.mutateAsync();
      setScanBanner(
        `Scheduled Alert Scan Completed: ${summary.createdCount} created, ${summary.updatedCount} refreshed (0 duplicates), ${summary.resolvedCount} auto-resolved, ${summary.activeOpenCount} currently open.`
      );
    } catch (err) {
      setScanBanner(extractApiErrorMessage(err));
    }
  };

  const handleAck = async (id: number) => {
    setScanBanner(null);
    try {
      await ackMutation.mutateAsync(id);
    } catch (err) {
      setScanBanner(extractApiErrorMessage(err));
    }
  };

  return (
    <div>
      <PageHeader
        title="Automated Inventory & Risk Alerts"
        description="Scheduled + on-demand detection of low stock, calculated stockout risk, expiring-soon batches, expired stock, and critical conditions with deduplication."
        demoLabel="Live Backend Connected (/api/v1/alerts)"
        actions={
          canMutate ? (
            <button
              type="button"
              onClick={handleEvaluate}
              disabled={evaluateMutation.isPending}
              className="inline-flex items-center gap-1.5 rounded-lg bg-navy-900 px-3.5 py-2 text-xs font-semibold text-white shadow-sm hover:bg-navy-800 disabled:opacity-60"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${evaluateMutation.isPending ? 'animate-spin' : ''}`} />
              Run Alert Scan Now
            </button>
          ) : undefined
        }
      />

      {scanBanner && (
        <div className="mb-4 flex items-center justify-between rounded-xl border border-teal-200 bg-teal-50 px-4 py-3 text-xs font-medium text-teal-900">
          <span>{scanBanner}</span>
          <button type="button" onClick={() => setScanBanner(null)} className="text-teal-700 hover:text-teal-900">
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      <div className="mb-5 grid grid-cols-1 gap-3 rounded-xl border border-slate-200 bg-white p-4 shadow-sm md:grid-cols-4">
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value as AlertStatus | 'ALL')}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value="OPEN">Open Alerts</option>
          <option value="ACKNOWLEDGED">Acknowledged</option>
          <option value="RESOLVED">Auto-Resolved</option>
          <option value="ALL">All Statuses</option>
        </select>

        <select
          value={severityFilter}
          onChange={(e) => setSeverityFilter(e.target.value as AlertSeverity | 'ALL')}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value="ALL">All Severities</option>
          <option value="CRITICAL">CRITICAL</option>
          <option value="HIGH">HIGH</option>
          <option value="MEDIUM">MEDIUM</option>
        </select>

        <select
          value={typeFilter}
          onChange={(e) => setTypeFilter(e.target.value as AlertType | 'ALL')}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value="ALL">All Alert Rules</option>
          <option value="CRITICAL_INVENTORY">CRITICAL_INVENTORY</option>
          <option value="LOW_STOCK">LOW_STOCK</option>
          <option value="STOCKOUT_RISK">STOCKOUT_RISK (Estimate)</option>
          <option value="EXPIRING_SOON">EXPIRING_SOON</option>
          <option value="EXPIRED_BATCH">EXPIRED_BATCH</option>
        </select>

        {isNetworkAdmin && (
          <select
            value={hospitalFilter}
            onChange={(e) => setHospitalFilter(e.target.value)}
            className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
          >
            <option value="ALL">All Hospitals</option>
            {hospitals.map((h) => (
              <option key={h.id} value={String(h.id)}>
                {h.name}
              </option>
            ))}
          </select>
        )}
      </div>

      {isError && (
        <div className="mb-4 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          {extractApiErrorMessage(error)}
        </div>
      )}

      <div className="space-y-3">
        {isLoading ? (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
            Loading alerts...
          </div>
        ) : alerts.length === 0 ? (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
            No alerts match the selected filters.
          </div>
        ) : (
          alerts.map((a) => (
            <div
              key={a.id}
              className="flex flex-col justify-between gap-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm sm:flex-row sm:items-center"
            >
              <div className="flex items-start gap-3.5">
                <div
                  className={`mt-0.5 rounded-lg p-2 ${
                    a.severity === 'CRITICAL'
                      ? 'bg-red-50 text-red-600'
                      : a.severity === 'HIGH'
                        ? 'bg-amber-50 text-amber-600'
                        : 'bg-slate-100 text-slate-600'
                  }`}
                >
                  <AlertTriangle className="h-5 w-5" />
                </div>
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <StatusBadge label={a.severity} tone={toneForSeverity(a.severity)} dot />
                    <StatusBadge label={String(a.alertType)} tone="navy" />
                    <StatusBadge
                      label={a.calculatedEstimate ? 'Calculated Estimate' : 'Actual Inventory Record'}
                      tone={a.calculatedEstimate ? 'slate' : 'teal'}
                    />
                    <span className="text-xs font-semibold text-slate-600">{a.hospitalName}</span>
                  </div>
                  <h2 className="mt-1.5 text-sm font-bold text-navy-900">{a.title}</h2>
                  <p className="mt-0.5 text-xs text-slate-600">{a.message}</p>
                </div>
              </div>

              <div className="flex shrink-0 items-center gap-2">
                {a.status === 'OPEN' && canMutate ? (
                  <button
                    type="button"
                    disabled={ackMutation.isPending}
                    onClick={() => handleAck(a.id)}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-xs font-semibold text-navy-900 hover:bg-slate-50"
                  >
                    <Check className="h-3.5 w-3.5" />
                    Acknowledge
                  </button>
                ) : (
                  <StatusBadge label={a.status} tone={toneForSeverity(a.status)} />
                )}
              </div>
            </div>
          ))
        )}
      </div>
    </div>
  );
}
