import {
  ArrowRight,
  CheckCircle2,
  MapPin,
  RefreshCw,
  ShieldCheck,
  Sparkles,
  X,
  XCircle,
} from 'lucide-react';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { extractApiErrorMessage } from '../api/client';
import {
  useDismissRecommendation,
  useGenerateRecommendations,
  useRecommendations,
} from '../api/redistribution';
import { useCreateTransfer } from '../api/transfers';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { PageHeader } from '../components/PageHeader';
import { StatusBadge } from '../components/StatusBadge';
import type { LiveRecommendationItem, RecommendationStatus } from '../types/mediflow';

export function RedistributionPage() {
  const { user } = useDemoAuth();
  const navigate = useNavigate();
  const canGenerate = user?.role !== 'ANALYST';
  const canDismiss = user?.role === 'NETWORK_ADMIN' || user?.role === 'HOSPITAL_ADMIN';
  const canConvert = user?.role === 'PHARMACIST' || user?.role === 'HOSPITAL_ADMIN' || user?.role === 'NETWORK_ADMIN';

  const [statusFilter, setStatusFilter] = useState<RecommendationStatus | 'ALL'>('SUGGESTED');
  const [banner, setBanner] = useState<string | null>(null);

  const { data: recommendations = [], isLoading, isError, error } = useRecommendations(statusFilter);
  const generateMutation = useGenerateRecommendations();
  const dismissMutation = useDismissRecommendation();
  const createTransferMutation = useCreateTransfer();

  const handleGenerate = async () => {
    setBanner(null);
    try {
      const res = await generateMutation.mutateAsync();
      setBanner(
        `Redistribution scan completed: ${res.recommendationsGenerated} active recommendation(s) generated (0 inventory changes; protected reserves enforced).`
      );
    } catch (err) {
      setBanner(extractApiErrorMessage(err));
    }
  };

  const handleConvert = async (rec: LiveRecommendationItem) => {
    setBanner(null);
    try {
      const created = await createTransferMutation.mutateAsync({
        recommendationId: rec.id,
        donorHospitalId: rec.donorHospitalId,
        receiverHospitalId: rec.receiverHospitalId,
        medicineId: rec.medicineId,
        requestedQty: rec.recommendedQty,
        priority: rec.nearExpiryRescue ? 'HIGH' : 'EMERGENCY',
        reason: `Redistribution match (Score ${rec.priorityScore.toFixed(1)}, ${rec.distanceKm.toFixed(1)} km)`,
      });
      setBanner(
        `Created transfer request ${created.transferNumber} (${created.requestedQty} units) — donor stock unchanged until dispatch.`
      );
    } catch (err) {
      setBanner(extractApiErrorMessage(err));
    }
  };

  const handleDismiss = async (id: number) => {
    setBanner(null);
    try {
      await dismissMutation.mutateAsync(id);
      setBanner(`Recommendation #${id} dismissed without modifying inventory.`);
    } catch (err) {
      setBanner(extractApiErrorMessage(err));
    }
  };

  return (
    <div>
      <PageHeader
        title="Smart Redistribution Recommendations"
        description="Matches projected deficits to donor surpluses exceeding protected stock (MAX(min stock, avg daily demand × (lead time + safety days))). Read-only against inventory."
        demoLabel="Live Backend Connected (/api/v1/redistribution)"
        actions={
          <div className="flex flex-wrap gap-2">
            {canGenerate && (
              <button
                type="button"
                onClick={handleGenerate}
                disabled={generateMutation.isPending}
                className="inline-flex items-center gap-1.5 rounded-lg bg-navy-900 px-3.5 py-2 text-xs font-semibold text-white shadow-sm hover:bg-navy-800 disabled:opacity-60"
              >
                <RefreshCw className={`h-3.5 w-3.5 ${generateMutation.isPending ? 'animate-spin' : ''}`} />
                Generate Recommendations
              </button>
            )}
            <button
              type="button"
              onClick={() => navigate('/transfers')}
              className="rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-xs font-semibold text-navy-900 hover:bg-slate-50"
            >
              Open Transfer Queue
            </button>
          </div>
        }
      />

      <div className="mb-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-teal-200 bg-teal-50/70 px-4 py-3 text-xs text-navy-900">
        <div className="flex items-center gap-2">
          <ShieldCheck className="h-4 w-4 shrink-0 text-teal-700" />
          <span>
            <strong>Hard Safety Rules:</strong> Exact medicine identity (generic, strength, dosage form) · Expired &amp; low shelf-life batches excluded · Donor protected reserve preserved · FEFO priority &amp; hospital proximity tie-breaker.
          </span>
        </div>
        <select
          aria-label="Filter recommendation status"
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value as RecommendationStatus | 'ALL')}
          className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs font-semibold text-navy-900"
        >
          <option value="SUGGESTED">Suggested Active</option>
          <option value="CONVERTED">Converted to Transfer</option>
          <option value="DISMISSED">Dismissed</option>
          <option value="ALL">All Statuses</option>
        </select>
      </div>

      {banner && (
        <div className="mb-4 flex items-center justify-between rounded-xl border border-teal-200 bg-teal-50 px-4 py-3 text-xs font-medium text-teal-900">
          <span>{banner}</span>
          <button type="button" onClick={() => setBanner(null)} className="text-teal-700 hover:text-teal-900">
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {isError && (
        <div className="mb-4 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          {extractApiErrorMessage(error)}
        </div>
      )}

      <div className="space-y-4">
        {isLoading ? (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
            Computing smart redistribution recommendations...
          </div>
        ) : recommendations.length === 0 ? (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
            No recommendations match this status filter. Click &ldquo;Generate Recommendations&rdquo; to evaluate current hospital stock &amp; deficits.
          </div>
        ) : (
          recommendations.map((rec) => {
            const remainingDonorAfter = rec.donorUsableStock - rec.recommendedQty;
            const isSuggested = rec.status === 'SUGGESTED';

            return (
              <div key={rec.id} className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
                <div className="flex flex-col gap-4 lg:flex-row lg:items-center lg:justify-between">
                  <div className="flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <StatusBadge label={`Score ${rec.priorityScore.toFixed(1)} / 100`} tone="teal" />
                      <StatusBadge label={rec.status} tone={isSuggested ? 'navy' : 'slate'} />
                      <StatusBadge label={`${rec.strength} · ${rec.dosageForm}`} tone="slate" />
                      {rec.nearExpiryRescue && <StatusBadge label="FEFO Near-Expiry Rescue" tone="amber" dot />}
                      <span className="inline-flex items-center gap-1 text-xs text-slate-500">
                        <MapPin className="h-3.5 w-3.5" />
                        {rec.distanceKm.toFixed(1)} km proximity
                      </span>
                    </div>

                    <h2 className="mt-2.5 text-lg font-bold text-navy-900">
                      {rec.medicineName}{' '}
                      <span className="font-mono text-xs font-normal text-slate-500">({rec.medicineCode})</span>
                    </h2>

                    <div className="mt-2 flex flex-wrap items-center gap-2 text-sm font-semibold text-navy-800">
                      <span>{rec.donorHospitalName}</span>
                      <ArrowRight className="h-4 w-4 text-teal-600" />
                      <span>{rec.receiverHospitalName}</span>
                      <span className="rounded-md bg-teal-50 px-2.5 py-0.5 text-xs font-bold text-teal-800 tabular-nums">
                        Recommended: {rec.recommendedQty} {rec.unitOfMeasure}
                      </span>
                    </div>

                    {rec.fefoBatchSummary && (
                      <p className="mt-1.5 font-mono text-[11px] text-slate-500">
                        FEFO Eligible Batches ({rec.eligibleBatchQty} avail): {rec.fefoBatchSummary}
                      </p>
                    )}
                    <p className="mt-1.5 text-xs leading-relaxed text-slate-600">{rec.reasonSummary}</p>
                  </div>

                  <div className="flex flex-col gap-3 rounded-xl border border-slate-200 bg-slate-50 p-4 lg:w-80">
                    <div className="grid grid-cols-2 gap-2.5 text-xs">
                      <div>
                        <p className="text-slate-500">Donor Post-Transfer</p>
                        <p className="font-bold text-teal-700 tabular-nums">
                          {remainingDonorAfter} / {rec.donorProtectedStock} protected
                        </p>
                        <p className="text-[11px] text-slate-500 tabular-nums">
                          Surplus cap: {rec.donorSurplus}
                        </p>
                      </div>
                      <div>
                        <p className="text-slate-500">Dest Deficit / Stock</p>
                        <p className="font-bold text-red-600 tabular-nums">
                          Deficit {rec.destinationDeficit} ({rec.receiverUsableStock} on hand)
                        </p>
                        <p className="text-[11px] text-slate-500 tabular-nums">
                          Target: {rec.destinationTargetStock}
                          {rec.receiverDaysOfCover !== null ? ` · ${rec.receiverDaysOfCover.toFixed(1)}d` : ''}
                        </p>
                      </div>
                    </div>

                    {isSuggested && (
                      <div className="flex gap-2">
                        {canConvert && (
                          <button
                            type="button"
                            onClick={() => handleConvert(rec)}
                            disabled={createTransferMutation.isPending}
                            className="inline-flex flex-1 items-center justify-center gap-1.5 rounded-lg bg-navy-900 px-3 py-2 text-xs font-semibold text-white hover:bg-navy-800 disabled:opacity-60"
                          >
                            <Sparkles className="h-3.5 w-3.5" />
                            Convert to Transfer
                          </button>
                        )}
                        {canDismiss && (
                          <button
                            type="button"
                            onClick={() => handleDismiss(rec.id)}
                            disabled={dismissMutation.isPending}
                            className="inline-flex items-center justify-center gap-1 rounded-lg border border-slate-300 bg-white px-2.5 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-100"
                            title="Dismiss recommendation"
                          >
                            <XCircle className="h-3.5 w-3.5" />
                          </button>
                        )}
                      </div>
                    )}

                    {rec.status === 'CONVERTED' && (
                      <div className="inline-flex items-center justify-center gap-1.5 rounded-lg border border-teal-200 bg-teal-50 px-3 py-2 text-xs font-semibold text-teal-800">
                        <CheckCircle2 className="h-4 w-4 text-teal-600" />
                        Converted to Transfer Request
                      </div>
                    )}
                  </div>
                </div>
              </div>
            );
          })
        )}
      </div>
    </div>
  );
}
