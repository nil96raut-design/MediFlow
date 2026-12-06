import { AlertTriangle, Calculator, FlaskConical, RefreshCw, X } from 'lucide-react';
import { useEffect, useState } from 'react';
import {
  Bar,
  CartesianGrid,
  ComposedChart,
  Legend,
  Line,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { useScopedHospitals } from '../api/auth';
import { extractApiErrorMessage } from '../api/client';
import {
  useForecasts,
  useForecastTrendAndEvaluation,
  useRecalculateForecasts,
} from '../api/forecasting';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { PageHeader } from '../components/PageHeader';
import { StatusBadge, toneForConfidence, toneForSeverity } from '../components/StatusBadge';
import type { ForecastConfidence, LiveForecastItem } from '../types/mediflow';

export function ForecastingPage() {
  const { user } = useDemoAuth();
  const isNetworkAdmin = user?.role === 'NETWORK_ADMIN';
  const canRecalculate = user?.role !== 'ANALYST';

  const [hospitalFilter, setHospitalFilter] = useState('ALL');
  const [confidenceFilter, setConfidenceFilter] = useState<ForecastConfidence | 'ALL'>('ALL');
  const [shortageOnly, setShortageOnly] = useState(false);
  const [horizonDays, setHorizonDays] = useState(14);
  const [holdoutDays, setHoldoutDays] = useState(7);
  const [selectedPairKey, setSelectedPairKey] = useState<string>('');
  const [banner, setBanner] = useState<string | null>(null);

  const selectedHospitalId =
    isNetworkAdmin && hospitalFilter !== 'ALL' ? Number(hospitalFilter) : undefined;

  const { data: hospitals = [] } = useScopedHospitals(isNetworkAdmin);
  const { data: forecasts = [], isLoading, isError, error } = useForecasts({
    hospitalId: selectedHospitalId,
    confidence: confidenceFilter,
    shortageOnly,
  });

  const recalcMutation = useRecalculateForecasts();

  useEffect(() => {
    if (forecasts.length === 0) {
      setSelectedPairKey('');
      return;
    }
    const stillPresent = forecasts.some(
      (f) => `${f.hospitalId}:${f.medicineId}` === selectedPairKey
    );
    if (!stillPresent) {
      // Prefer a pair with rich history / shortage so initial chart + MAE/MAPE are meaningful
      const preferred =
        forecasts.find((f) => f.confidenceLevel === 'HIGH' && f.predictedShortageQty > 0) ??
        forecasts.find((f) => f.confidenceLevel === 'HIGH') ??
        forecasts[0];
      setSelectedPairKey(`${preferred.hospitalId}:${preferred.medicineId}`);
    }
  }, [forecasts, selectedPairKey]);

  const activeForecast: LiveForecastItem | undefined =
    forecasts.find((f) => `${f.hospitalId}:${f.medicineId}` === selectedPairKey) ?? forecasts[0];

  const { data: trendData, isLoading: trendLoading } = useForecastTrendAndEvaluation({
    hospitalId: activeForecast?.hospitalId,
    medicineId: activeForecast?.medicineId,
    horizonDays,
    holdoutDays,
  });

  const handleRecalculate = async () => {
    setBanner(null);
    try {
      const res = await recalcMutation.mutateAsync(selectedHospitalId);
      setBanner(
        `Forecasts recalculated (${res.modelVersion} · ${res.forecastDate}): ${res.pairsEvaluated} hospital-medicine pair(s) stored in demand_forecasts (${res.shortageCount} predicted shortage, ${res.lowConfidenceCount} low confidence, ${res.unavailableCount} unavailable).`
      );
    } catch (err) {
      setBanner(extractApiErrorMessage(err));
    }
  };

  const chartSeries = trendData?.series ?? [];
  const evaluation = trendData?.evaluation;
  const activeDetail = trendData?.forecast ?? activeForecast;
  const modelVersionLabel = activeDetail?.modelVersion ?? 'WMA_7_28_V1';

  return (
    <div>
      <PageHeader
        title="Demand Forecasting & Held-Out Validation"
        description="Deterministic Weighted Moving Average (WMA_7_28_V1: 0.7 × last 7d avg + 0.3 × last 28d avg) stored in demand_forecasts with walk-forward MAE/MAPE evaluation."
        demoLabel="Live Backend Connected (/api/v1/forecasts)"
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge label={`Model: ${modelVersionLabel}`} tone="navy" />
            {canRecalculate && (
              <button
                type="button"
                onClick={handleRecalculate}
                disabled={recalcMutation.isPending}
                className="inline-flex items-center gap-1.5 rounded-lg bg-navy-900 px-3.5 py-2 text-xs font-semibold text-white shadow-sm hover:bg-navy-800 disabled:opacity-60"
              >
                <RefreshCw className={`h-3.5 w-3.5 ${recalcMutation.isPending ? 'animate-spin' : ''}`} />
                Recalculate Forecasts
              </button>
            )}
          </div>
        }
      />

      {banner && (
        <div className="mb-4 flex items-center justify-between rounded-xl border border-teal-200 bg-teal-50 px-4 py-3 text-xs font-medium text-teal-900">
          <span>{banner}</span>
          <button type="button" onClick={() => setBanner(null)} className="text-teal-700 hover:text-teal-900">
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {/* Filter Toolbar */}
      <div className="mb-5 grid grid-cols-1 gap-3 rounded-xl border border-slate-200 bg-white p-4 shadow-sm md:grid-cols-5">
        {isNetworkAdmin ? (
          <select
            aria-label="Filter forecasts by hospital"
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
        ) : (
          <div className="flex items-center rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs font-semibold text-navy-900">
            Scope: {user?.hospitalName}
          </div>
        )}

        <select
          aria-label="Filter by confidence level"
          value={confidenceFilter}
          onChange={(e) => setConfidenceFilter(e.target.value as ForecastConfidence | 'ALL')}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value="ALL">All Confidence Levels</option>
          <option value="HIGH">HIGH Confidence</option>
          <option value="MEDIUM">MEDIUM Confidence</option>
          <option value="LOW">LOW Confidence</option>
          <option value="UNAVAILABLE">UNAVAILABLE (No History)</option>
        </select>

        <select
          aria-label="Forecast projection horizon"
          value={horizonDays}
          onChange={(e) => setHorizonDays(Number(e.target.value))}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value={7}>Horizon: Next 7 Days</option>
          <option value={14}>Horizon: Next 14 Days</option>
        </select>

        <select
          aria-label="Holdout backtest window"
          value={holdoutDays}
          onChange={(e) => setHoldoutDays(Number(e.target.value))}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value={7}>Backtest: Last 7 Days</option>
          <option value={14}>Backtest: Last 14 Days</option>
        </select>

        <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-semibold text-navy-900">
          <input
            type="checkbox"
            checked={shortageOnly}
            onChange={(e) => setShortageOnly(e.target.checked)}
            className="rounded border-slate-300 text-teal-600 focus:ring-teal-600"
          />
          Predicted Shortages Only
        </label>
      </div>

      {isError && (
        <div className="mb-5 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          {extractApiErrorMessage(error)}
        </div>
      )}

      {/* Selected Pair Trajectory Chart & Held-Out MAE/MAPE Panel */}
      <div className="mb-6 grid grid-cols-1 gap-6 lg:grid-cols-3">
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm lg:col-span-2">
          <div className="mb-4 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            <div>
              <h2 className="text-base font-bold text-navy-900">
                Consumption Forecast, Stock Trajectory &amp; Reorder Threshold
              </h2>
              <p className="text-xs text-slate-500">
                Historical consumption vs. WMA_7_28_V1 predicted consumption, projected stock balance, and reorder point
              </p>
            </div>
            <select
              aria-label="Select hospital and medicine for forecast chart"
              value={selectedPairKey}
              onChange={(e) => setSelectedPairKey(e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-navy-900 focus:border-teal-600 focus:outline-none"
            >
              {forecasts.map((f) => (
                <option key={`${f.hospitalId}:${f.medicineId}`} value={`${f.hospitalId}:${f.medicineId}`}>
                  {f.hospitalName} — {f.medicineCode} ({f.confidenceLevel})
                </option>
              ))}
            </select>
          </div>

          {activeDetail && (activeDetail.confidenceLevel === 'LOW' || activeDetail.confidenceLevel === 'UNAVAILABLE') && (
            <div
              className={`mb-4 flex items-start gap-2.5 rounded-lg border px-3.5 py-2.5 text-xs ${
                activeDetail.confidenceLevel === 'UNAVAILABLE'
                  ? 'border-slate-300 bg-slate-50 text-slate-800'
                  : 'border-amber-200 bg-amber-50 text-amber-900'
              }`}
            >
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-amber-600" />
              <div>
                <span className="font-bold">
                  {activeDetail.confidenceLevel === 'UNAVAILABLE'
                    ? 'Forecast Unavailable'
                    : 'Low Confidence Warning'}
                  :{' '}
                </span>
                <span>{activeDetail.confidenceReason}</span>
              </div>
            </div>
          )}

          {activeDetail && (
            <div className="mb-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
              <div className="rounded-lg border border-slate-200 bg-slate-50 p-2.5">
                <p className="text-[11px] font-medium text-slate-500">Daily Forecast (WMA)</p>
                <p className="text-sm font-bold text-navy-900 tabular-nums">
                  {activeDetail.avgDailyDemand.toFixed(2)} /day
                </p>
              </div>
              <div className="rounded-lg border border-slate-200 bg-slate-50 p-2.5">
                <p className="text-[11px] font-medium text-slate-500">Available / Reorder Point</p>
                <p className="text-sm font-bold text-navy-900 tabular-nums">
                  {activeDetail.currentUsableStock} / {activeDetail.reorderPointQty}
                </p>
              </div>
              <div className="rounded-lg border border-slate-200 bg-slate-50 p-2.5">
                <p className="text-[11px] font-medium text-slate-500">Estimated Days of Stock</p>
                <p className="text-sm font-bold text-teal-700 tabular-nums">
                  {activeDetail.daysOfCover !== null ? `${activeDetail.daysOfCover.toFixed(1)} days` : 'Unavailable'}
                </p>
              </div>
              <div className="rounded-lg border border-slate-200 bg-slate-50 p-2.5">
                <p className="text-[11px] font-medium text-slate-500">Predicted Shortage (14d)</p>
                <p
                  className={`text-sm font-bold tabular-nums ${
                    activeDetail.predictedShortageQty > 0 ? 'text-red-700' : 'text-teal-700'
                  }`}
                >
                  {activeDetail.predictedShortageQty > 0 ? `${activeDetail.predictedShortageQty} units` : '0 (Covered)'}
                </p>
              </div>
            </div>
          )}

          <div className="h-72 w-full">
            {trendLoading ? (
              <div className="flex h-full items-center justify-center text-xs text-slate-500">
                Loading forecast series...
              </div>
            ) : (
              <ResponsiveContainer width="100%" height="100%">
                <ComposedChart data={chartSeries} margin={{ top: 10, right: 12, left: -12, bottom: 0 }}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#E2E8F0" />
                  <XAxis dataKey="label" tick={{ fontSize: 10, fill: '#64748B' }} minTickGap={16} />
                  <YAxis
                    yAxisId="demand"
                    tick={{ fontSize: 11, fill: '#0B1F3A' }}
                    label={{ value: 'Units/day', angle: -90, position: 'insideLeft', fontSize: 10, fill: '#64748B' }}
                  />
                  <YAxis
                    yAxisId="stock"
                    orientation="right"
                    tick={{ fontSize: 11, fill: '#2563EB' }}
                  />
                  <Tooltip />
                  <Legend wrapperStyle={{ fontSize: 11 }} />
                  <Bar
                    yAxisId="demand"
                    dataKey="historicalConsumption"
                    name="Historical consumption"
                    fill="#0B1F3A"
                    radius={[3, 3, 0, 0]}
                  />
                  <Line
                    yAxisId="demand"
                    type="monotone"
                    dataKey="predictedConsumption"
                    name="Predicted consumption"
                    stroke="#0D9488"
                    strokeWidth={2.5}
                    strokeDasharray="5 4"
                    dot={false}
                    connectNulls={false}
                  />
                  <Line
                    yAxisId="stock"
                    type="monotone"
                    dataKey="availableStock"
                    name="Available stock"
                    stroke="#2563EB"
                    strokeWidth={2}
                    dot={{ r: 2 }}
                    connectNulls={false}
                  />
                  <Line
                    yAxisId="stock"
                    type="monotone"
                    dataKey="reorderThreshold"
                    name="Reorder threshold"
                    stroke="#D97706"
                    strokeWidth={2}
                    strokeDasharray="6 3"
                    dot={false}
                  />
                </ComposedChart>
              </ResponsiveContainer>
            )}
          </div>
        </div>

        {/* Held-Out Historical Validation Card (MAE / MAPE) */}
        <div className="flex flex-col justify-between rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <div>
            <div className="mb-3 flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <FlaskConical className="h-4 w-4 text-teal-700" />
                <h2 className="text-base font-bold text-navy-900">Held-Out Evaluation</h2>
              </div>
              <StatusBadge label={evaluation?.modelVersion ?? modelVersionLabel} tone="navy" />
            </div>

            <div className="mb-3 rounded-lg border border-slate-200 bg-slate-50 p-3 text-xs text-slate-600">
              <div className="mb-1 flex items-center justify-between">
                <span className="font-semibold text-navy-900">Walk-Forward Backtest</span>
                <StatusBadge
                  label={evaluation?.status ?? 'PENDING'}
                  tone={evaluation?.status === 'EVALUATED' ? 'teal' : 'amber'}
                />
              </div>
              <p>{evaluation?.note ?? 'Select a forecast row to run leak-free held-out evaluation.'}</p>
            </div>

            <div className="grid grid-cols-2 gap-3">
              <div className="rounded-lg border border-slate-200 bg-white p-3">
                <p className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">MAE</p>
                <p className="mt-1 text-xl font-bold text-navy-900 tabular-nums">
                  {evaluation?.mae !== null && evaluation?.mae !== undefined
                    ? `${evaluation.mae.toFixed(2)}`
                    : 'N/A'}
                </p>
                <p className="text-[11px] text-slate-500">units/day abs error</p>
              </div>
              <div className="rounded-lg border border-slate-200 bg-white p-3">
                <p className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">MAPE</p>
                <p className="mt-1 text-xl font-bold text-navy-900 tabular-nums">
                  {evaluation?.mape !== null && evaluation?.mape !== undefined
                    ? `${evaluation.mape.toFixed(2)}%`
                    : 'N/A'}
                </p>
                <p className="text-[11px] text-slate-500">
                  {evaluation?.mapeEvaluatedPointsCount
                    ? `${evaluation.mapeEvaluatedPointsCount} non-zero day(s)`
                    : 'mean % error'}
                </p>
              </div>
            </div>

            {evaluation && evaluation.points.length > 0 && (
              <div className="mt-4 max-h-52 overflow-y-auto rounded-lg border border-slate-200">
                <table className="w-full text-left text-xs">
                  <thead className="sticky top-0 border-b border-slate-200 bg-slate-50 text-[10px] uppercase text-slate-500">
                    <tr>
                      <th className="px-2.5 py-2">Date</th>
                      <th className="px-2.5 py-2 text-right">Actual</th>
                      <th className="px-2.5 py-2 text-right">Pred</th>
                      <th className="px-2.5 py-2 text-right">|Err|</th>
                      <th className="px-2.5 py-2 text-right">APE</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {evaluation.points.map((pt) => (
                      <tr key={pt.date}>
                        <td className="px-2.5 py-1.5 font-mono text-slate-600">{pt.date}</td>
                        <td className="px-2.5 py-1.5 text-right font-semibold text-navy-900 tabular-nums">
                          {pt.actualConsumption}
                        </td>
                        <td className="px-2.5 py-1.5 text-right text-teal-700 tabular-nums">
                          {pt.predictedConsumption.toFixed(1)}
                        </td>
                        <td className="px-2.5 py-1.5 text-right text-slate-700 tabular-nums">
                          {pt.absoluteError.toFixed(2)}
                        </td>
                        <td className="px-2.5 py-1.5 text-right text-slate-600 tabular-nums">
                          {pt.percentageError !== null ? `${pt.percentageError.toFixed(1)}%` : '—'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>

          <div className="mt-4 flex items-center gap-1.5 text-[11px] text-slate-500">
            <Calculator className="h-3.5 w-3.5 text-slate-400" />
            <span>Formula: 0.7 × avg(last 7d) + 0.3 × avg(last 28d); zero future leakage in MAE/MAPE.</span>
          </div>
        </div>
      </div>

      {/* Forecasts Matrix Table */}
      <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 px-5 py-3.5">
          <div>
            <h3 className="text-sm font-bold text-navy-900">
              Persisted demand_forecasts Matrix ({forecasts.length})
            </h3>
            <p className="text-xs text-slate-500">Click any row to inspect its forecast trajectory and MAE/MAPE holdout validation</p>
          </div>
          <StatusBadge label={`Version: ${modelVersionLabel}`} tone="navy" />
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-3 font-semibold">Hospital</th>
                <th className="px-4 py-3 font-semibold">Medicine</th>
                <th className="px-4 py-3 text-right font-semibold">7d / 28d Avg</th>
                <th className="px-4 py-3 text-right font-semibold">Daily Forecast</th>
                <th className="px-4 py-3 text-right font-semibold">7d / 14d Demand</th>
                <th className="px-4 py-3 text-right font-semibold">Stock / Reorder</th>
                <th className="px-4 py-3 text-right font-semibold">Days Cover</th>
                <th className="px-4 py-3 text-right font-semibold">Shortage Qty</th>
                <th className="px-4 py-3 font-semibold">Confidence</th>
                <th className="px-4 py-3 text-right font-semibold">Risk</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {isLoading ? (
                <tr>
                  <td colSpan={10} className="px-4 py-8 text-center text-sm text-slate-500">
                    Loading forecasts...
                  </td>
                </tr>
              ) : forecasts.length === 0 ? (
                <tr>
                  <td colSpan={10} className="px-4 py-8 text-center text-sm text-slate-500">
                    No forecasts match the active filters.
                  </td>
                </tr>
              ) : (
                forecasts.map((f) => {
                  const key = `${f.hospitalId}:${f.medicineId}`;
                  const isSelected = key === selectedPairKey;
                  return (
                    <tr
                      key={f.id}
                      onClick={() => setSelectedPairKey(key)}
                      className={`cursor-pointer transition-colors hover:bg-slate-50 ${
                        isSelected ? 'bg-teal-50/50' : ''
                      }`}
                    >
                      <td className="px-4 py-3.5 text-xs font-semibold text-navy-900">{f.hospitalName}</td>
                      <td className="px-4 py-3.5">
                        <p className="font-semibold text-navy-900">{f.medicineName}</p>
                        <p className="font-mono text-xs text-slate-500">
                          {f.medicineCode} · {f.modelVersion}
                        </p>
                      </td>
                      <td className="px-4 py-3.5 text-right text-xs text-slate-600 tabular-nums">
                        {f.avgLast7d.toFixed(1)} / {f.avgLast28d.toFixed(1)}
                      </td>
                      <td className="px-4 py-3.5 text-right font-bold text-navy-900 tabular-nums">
                        {f.avgDailyDemand.toFixed(2)}
                      </td>
                      <td className="px-4 py-3.5 text-right text-xs tabular-nums">
                        <span className="font-semibold text-navy-900">{f.predicted7dDemand.toFixed(1)}</span>
                        <span className="text-slate-400"> / </span>
                        <span className="text-slate-700">{f.predicted14dDemand.toFixed(1)}</span>
                      </td>
                      <td className="px-4 py-3.5 text-right text-xs tabular-nums">
                        <span className="font-semibold text-navy-900">{f.currentUsableStock}</span>
                        <span className="text-slate-500"> / RP {f.reorderPointQty}</span>
                      </td>
                      <td className="px-4 py-3.5 text-right font-bold tabular-nums">
                        {f.daysOfCover !== null ? `${f.daysOfCover.toFixed(1)}d` : '—'}
                      </td>
                      <td
                        className={`px-4 py-3.5 text-right font-bold tabular-nums ${
                          f.predictedShortageQty > 0 ? 'text-red-700' : 'text-teal-700'
                        }`}
                      >
                        {f.predictedShortageQty}
                      </td>
                      <td className="px-4 py-3.5">
                        <StatusBadge
                          label={`${f.confidenceLevel} (${f.historyDaysCount}d)`}
                          tone={toneForConfidence(f.confidenceLevel)}
                        />
                      </td>
                      <td className="px-4 py-3.5 text-right">
                        <StatusBadge label={f.riskLevel} tone={toneForSeverity(f.riskLevel)} dot />
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
