import React, { useState } from 'react';
import {
  AlertCircle,
  ArrowDownCircle,
  ArrowUpCircle,
  FileSpreadsheet,
  PackagePlus,
  Search,
  SlidersHorizontal,
  Trash2,
  X,
} from 'lucide-react';
import { useScopedHospitals } from '../api/auth';
import { extractApiErrorMessage } from '../api/client';
import {
  useInventoryBatches,
  useInventorySummary,
  useOpeningStock,
  usePurchaseReceipt,
  useStockAdjustment,
  useWriteOffExpired,
} from '../api/inventory';
import { useDailyConsumptions, useRecordDailyConsumption } from '../api/consumption';
import { useStockMovements } from '../api/ledger';
import { useMedicines } from '../api/medicines';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { PageHeader } from '../components/PageHeader';
import { StatusBadge, toneForSeverity } from '../components/StatusBadge';
import type { BatchStatus, InventoryBatchItem, MovementType } from '../types/mediflow';

type ViewTab = 'BATCHES' | 'SUMMARY' | 'CONSUMPTION' | 'LEDGER';
type ModalMode = 'OPENING_STOCK' | 'PURCHASE_RECEIPT' | 'CONSUMPTION' | 'ADJUSTMENT' | null;

function localDateIso(): string {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function InventoryPage() {
  const { user } = useDemoAuth();
  const canMutateStock = user?.role === 'PHARMACIST' || user?.role === 'HOSPITAL_ADMIN';
  const isNetworkAdmin = user?.role === 'NETWORK_ADMIN';

  const [activeTab, setActiveTab] = useState<ViewTab>('BATCHES');
  const [query, setQuery] = useState('');
  const [hospitalFilter, setHospitalFilter] = useState<string>('ALL');
  const [medicineFilter, setMedicineFilter] = useState<string>('ALL');
  const [statusFilter, setStatusFilter] = useState<BatchStatus | 'ALL'>('ALL');
  const [expiringOnly, setExpiringOnly] = useState(false);
  const [movementTypeFilter, setMovementTypeFilter] = useState<MovementType | 'ALL'>('ALL');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const todayStr = localDateIso();

  const selectedHospitalId =
    isNetworkAdmin && hospitalFilter !== 'ALL' ? Number(hospitalFilter) : undefined;
  const selectedMedicineId = medicineFilter !== 'ALL' ? Number(medicineFilter) : undefined;

  const { data: hospitals = [] } = useScopedHospitals(isNetworkAdmin);
  const { data: medicines = [] } = useMedicines({ activeOnly: true });
  const {
    data: batches = [],
    isLoading: batchesLoading,
    isError: batchesError,
    error: batchesErrObj,
  } = useInventoryBatches({
    hospitalId: selectedHospitalId,
    medicineId: selectedMedicineId,
    status: statusFilter,
    expiringWithinDays: expiringOnly ? 45 : undefined,
    q: query,
  });

  const { data: summary = [], isLoading: summaryLoading } = useInventorySummary(selectedHospitalId);
  const { data: consumptions = [], isLoading: consumptionsLoading } = useDailyConsumptions({
    hospitalId: selectedHospitalId,
    medicineId: selectedMedicineId,
    fromDate: fromDate || undefined,
    toDate: toDate || undefined,
  });
  const { data: movements = [], isLoading: movementsLoading } = useStockMovements({
    hospitalId: selectedHospitalId,
    medicineId: selectedMedicineId,
    movementType: movementTypeFilter,
  });

  const openingMutation = useOpeningStock();
  const purchaseMutation = usePurchaseReceipt();
  const consumptionMutation = useRecordDailyConsumption();
  const adjustmentMutation = useStockAdjustment();
  const writeOffMutation = useWriteOffExpired();

  const [modalMode, setModalMode] = useState<ModalMode>(null);
  const [modalError, setModalError] = useState<string | null>(null);
  const [toastMsg, setToastMsg] = useState<string | null>(null);

  const defaultMfg = new Date(Date.now() - 30 * 86400_000).toISOString().slice(0, 10);
  const defaultExp = new Date(Date.now() + 180 * 86400_000).toISOString().slice(0, 10);

  const [intakeForm, setIntakeForm] = useState({
    medicineId: '',
    batchNumber: '',
    supplierName: '',
    manufacturerName: '',
    manufactureDate: defaultMfg,
    expiryDate: defaultExp,
    quantity: 100,
    unitCost: '10.00',
    referenceCode: '',
    notes: '',
  });

  const [consumeForm, setConsumeForm] = useState({
    medicineId: '',
    batchId: '',
    consumptionDate: todayStr,
    quantityConsumed: 10,
    wardOrDepartment: 'General Ward',
    notes: '',
  });

  const [adjustForm, setAdjustForm] = useState<{
    batch: InventoryBatchItem | null;
    quantityDelta: number;
    reason: string;
    referenceCode: string;
  }>({
    batch: null,
    quantityDelta: -5,
    reason: '',
    referenceCode: '',
  });

  const openIntakeModal = (mode: 'OPENING_STOCK' | 'PURCHASE_RECEIPT') => {
    setModalError(null);
    setIntakeForm({
      medicineId: medicines[0] ? String(medicines[0].id) : '',
      batchNumber: '',
      supplierName: '',
      manufacturerName: '',
      manufactureDate: defaultMfg,
      expiryDate: defaultExp,
      quantity: 100,
      unitCost: '10.00',
      referenceCode: '',
      notes: '',
    });
    setModalMode(mode);
  };

  const openConsumptionModal = () => {
    setModalError(null);
    setConsumeForm({
      medicineId: medicines[0] ? String(medicines[0].id) : '',
      batchId: '',
      consumptionDate: todayStr,
      quantityConsumed: 10,
      wardOrDepartment: 'OPD / Pharmacy',
      notes: '',
    });
    setModalMode('CONSUMPTION');
  };

  const openAdjustModal = (batch: InventoryBatchItem) => {
    setModalError(null);
    setAdjustForm({
      batch,
      quantityDelta: -1,
      reason: '',
      referenceCode: '',
    });
    setModalMode('ADJUSTMENT');
  };

  const handleIntakeSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setModalError(null);
    try {
      const base = {
        medicineId: Number(intakeForm.medicineId),
        batchNumber: intakeForm.batchNumber,
        supplierName: intakeForm.supplierName,
        manufacturerName: intakeForm.manufacturerName,
        manufactureDate: intakeForm.manufactureDate,
        expiryDate: intakeForm.expiryDate,
        quantity: Number(intakeForm.quantity),
        unitCost: Number(intakeForm.unitCost),
        notes: intakeForm.notes || undefined,
      };
      const res =
        modalMode === 'OPENING_STOCK'
          ? await openingMutation.mutateAsync(base)
          : await purchaseMutation.mutateAsync({
              ...base,
              referenceCode: intakeForm.referenceCode || undefined,
            });
      setToastMsg(
        `${res.movementType}: recorded ${res.totalQuantityChanged > 0 ? `+${res.totalQuantityChanged}` : res.totalQuantityChanged} units & created immutable ledger entry.`
      );
      setModalMode(null);
    } catch (err) {
      setModalError(extractApiErrorMessage(err));
    }
  };

  const handleConsumeSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setModalError(null);
    try {
      const res = await consumptionMutation.mutateAsync({
        medicineId: Number(consumeForm.medicineId),
        batchId: consumeForm.batchId ? Number(consumeForm.batchId) : undefined,
        consumptionDate: consumeForm.consumptionDate || todayStr,
        quantityConsumed: Number(consumeForm.quantityConsumed),
        wardOrDepartment: consumeForm.wardOrDepartment || undefined,
        notes: consumeForm.notes || undefined,
      });
      setToastMsg(
        `DAILY CONSUMPTION (${res.consumption.consumptionDate}): deducted ${res.consumption.quantityConsumed} units across ${res.fefoBatchDeductions.length} FEFO batch(es).`
      );
      setModalMode(null);
    } catch (err) {
      setModalError(extractApiErrorMessage(err));
    }
  };

  const handleAdjustSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!adjustForm.batch) return;
    setModalError(null);
    try {
      const res = await adjustmentMutation.mutateAsync({
        batchId: adjustForm.batch.id,
        quantityDelta: Number(adjustForm.quantityDelta),
        reason: adjustForm.reason,
        referenceCode: adjustForm.referenceCode || undefined,
      });
      setToastMsg(
        `ADJUSTMENT: batch ${adjustForm.batch.batchNumber} updated by ${res.totalQuantityChanged > 0 ? `+${res.totalQuantityChanged}` : res.totalQuantityChanged} units.`
      );
      setModalMode(null);
    } catch (err) {
      setModalError(extractApiErrorMessage(err));
    }
  };

  const handleWriteOff = async (batch: InventoryBatchItem) => {
    setToastMsg(null);
    try {
      const res = await writeOffMutation.mutateAsync({
        batchId: batch.id,
        reason: 'Expired batch write-off',
      });
      setToastMsg(`EXPIRED_WRITE_OFF: cleared ${Math.abs(res.totalQuantityChanged)} expired units from ${batch.batchNumber}.`);
    } catch (err) {
      setToastMsg(extractApiErrorMessage(err));
    }
  };

  return (
    <div>
      <PageHeader
        title="Batch Inventory & Immutable Stock Ledger"
        description="Hospital-isolated FEFO batch balances. Every opening balance, purchase receipt, consumption, and adjustment executes atomically with a stock_movement record."
        demoLabel="Live Backend Connected (/api/v1/inventory & /ledger)"
        actions={
          canMutateStock ? (
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                onClick={() => openIntakeModal('OPENING_STOCK')}
                className="inline-flex items-center gap-1.5 rounded-lg border border-navy-900 bg-white px-3 py-2 text-xs font-semibold text-navy-900 hover:bg-navy-50"
              >
                <PackagePlus className="h-3.5 w-3.5" />
                Opening Stock
              </button>
              <button
                type="button"
                onClick={() => openIntakeModal('PURCHASE_RECEIPT')}
                className="inline-flex items-center gap-1.5 rounded-lg bg-teal-600 px-3 py-2 text-xs font-semibold text-white hover:bg-teal-700"
              >
                <ArrowUpCircle className="h-3.5 w-3.5" />
                Purchase Receipt
              </button>
              <button
                type="button"
                onClick={openConsumptionModal}
                className="inline-flex items-center gap-1.5 rounded-lg bg-navy-900 px-3 py-2 text-xs font-semibold text-white hover:bg-navy-800"
              >
                <ArrowDownCircle className="h-3.5 w-3.5" />
                Record Consumption
              </button>
            </div>
          ) : (
            <StatusBadge label={`Read-Only for ${user?.role} (Switch to Pharmacist/Admin to record stock)`} tone="navy" />
          )
        }
      />

      {toastMsg && (
        <div className="mb-4 flex items-center justify-between rounded-xl border border-teal-200 bg-teal-50 px-4 py-3 text-xs font-medium text-teal-900">
          <span>{toastMsg}</span>
          <button type="button" onClick={() => setToastMsg(null)} className="text-teal-700 hover:text-teal-900">
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      <div className="mb-4 flex flex-wrap gap-2">
        {(
          [
            { id: 'BATCHES', label: `Batch Inventory (${batches.length})` },
            { id: 'SUMMARY', label: `Medicine Summary (${summary.length})` },
            { id: 'CONSUMPTION', label: `Daily Consumption (${consumptions.length})` },
            { id: 'LEDGER', label: `Stock Movement History (${movements.length})` },
          ] as const
        ).map((tab) => (
          <button
            key={tab.id}
            type="button"
            onClick={() => setActiveTab(tab.id)}
            className={`rounded-lg px-4 py-2 text-xs font-semibold transition ${
              activeTab === tab.id
                ? 'bg-navy-900 text-white shadow-sm'
                : 'border border-slate-200 bg-white text-slate-600 hover:bg-slate-50'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      <div className="mb-5 grid grid-cols-1 gap-3 rounded-xl border border-slate-200 bg-white p-4 shadow-sm md:grid-cols-5">
        {activeTab === 'BATCHES' && (
          <div className="relative md:col-span-2">
            <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
            <input
              type="text"
              placeholder="Search batch #, medicine, supplier, manufacturer..."
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              className="w-full rounded-lg border border-slate-300 py-2 pl-9 pr-3 text-sm focus:border-teal-600 focus:outline-none"
            />
          </div>
        )}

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

        <select
          value={medicineFilter}
          onChange={(e) => setMedicineFilter(e.target.value)}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value="ALL">All Medicines</option>
          {medicines.map((m) => (
            <option key={m.id} value={String(m.id)}>
              {m.genericName} {m.strength}
            </option>
          ))}
        </select>

        {activeTab === 'BATCHES' && (
          <>
            <select
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value as BatchStatus | 'ALL')}
              className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
            >
              <option value="ALL">All Statuses</option>
              <option value="ACTIVE">ACTIVE</option>
              <option value="DEPLETED">DEPLETED</option>
              <option value="EXPIRED">EXPIRED</option>
            </select>

            <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-semibold text-amber-800">
              <input
                type="checkbox"
                checked={expiringOnly}
                onChange={(e) => setExpiringOnly(e.target.checked)}
                className="rounded border-slate-300 text-amber-600 focus:ring-amber-600"
              />
              Expiring &le; 45 days
            </label>
          </>
        )}

        {activeTab === 'CONSUMPTION' && (
          <>
            <input
              type="date"
              aria-label="From Date"
              value={fromDate}
              onChange={(e) => setFromDate(e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
            />
            <input
              type="date"
              aria-label="To Date"
              value={toDate}
              onChange={(e) => setToDate(e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
            />
          </>
        )}

        {activeTab === 'LEDGER' && (
          <select
            value={movementTypeFilter}
            onChange={(e) => setMovementTypeFilter(e.target.value as MovementType | 'ALL')}
            className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
          >
            <option value="ALL">All Movement Types</option>
            <option value="OPENING_STOCK">OPENING_STOCK</option>
            <option value="PURCHASE_RECEIPT">PURCHASE_RECEIPT</option>
            <option value="CONSUMPTION">CONSUMPTION</option>
            <option value="ADJUSTMENT">ADJUSTMENT</option>
            <option value="EXPIRED_WRITE_OFF">EXPIRED_WRITE_OFF</option>
          </select>
        )}
      </div>

      {batchesError && (
        <div className="mb-4 flex items-center gap-2 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          <AlertCircle className="h-4 w-4 shrink-0" />
          <span>{extractApiErrorMessage(batchesErrObj)}</span>
        </div>
      )}

      {activeTab === 'BATCHES' && (
        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-3 font-semibold">Batch &amp; Supplier</th>
                  <th className="px-4 py-3 font-semibold">Medicine</th>
                  <th className="px-4 py-3 font-semibold">Hospital</th>
                  <th className="px-4 py-3 font-semibold">Mfg / Expiry</th>
                  <th className="px-4 py-3 text-right font-semibold">Unit Cost</th>
                  <th className="px-4 py-3 text-right font-semibold">Qty On Hand</th>
                  <th className="px-4 py-3 font-semibold">Status</th>
                  {canMutateStock && <th className="px-4 py-3 text-right font-semibold">Actions</th>}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {batchesLoading ? (
                  <tr>
                    <td colSpan={canMutateStock ? 8 : 7} className="px-4 py-8 text-center text-sm text-slate-500">
                      Loading batch inventory...
                    </td>
                  </tr>
                ) : batches.length === 0 ? (
                  <tr>
                    <td colSpan={canMutateStock ? 8 : 7} className="px-4 py-8 text-center text-sm text-slate-500">
                      No inventory batches found for the current filters.
                    </td>
                  </tr>
                ) : (
                  batches.map((b) => {
                    const displayStatus =
                      b.status === 'EXPIRED' ? 'EXPIRED' : b.expiringSoon ? 'EXPIRING_SOON' : b.status;
                    return (
                      <tr key={b.id} className="hover:bg-slate-50">
                        <td className="px-4 py-3.5">
                          <p className="font-mono text-xs font-bold text-navy-900">{b.batchNumber}</p>
                          <p className="text-[11px] text-slate-500">
                            {b.supplierName} · Mfg: {b.manufacturerName}
                          </p>
                        </td>
                        <td className="px-4 py-3.5">
                          <p className="font-semibold text-navy-900">{b.medicineName}</p>
                          <p className="text-xs text-slate-500">{b.medicineCode}</p>
                        </td>
                        <td className="px-4 py-3.5 text-xs text-slate-700">{b.hospitalName}</td>
                        <td className="px-4 py-3.5">
                          <p className="text-xs font-semibold text-navy-900 tabular-nums">{b.expiryDate}</p>
                          <p
                            className={`text-[11px] font-medium ${
                              b.daysRemaining <= 0
                                ? 'text-red-600'
                                : b.daysRemaining <= 45
                                  ? 'text-amber-700'
                                  : 'text-slate-500'
                            }`}
                          >
                            {b.daysRemaining <= 0
                              ? `Expired ${Math.abs(b.daysRemaining)}d ago`
                              : `${b.daysRemaining}d left (Mfg ${b.manufactureDate})`}
                          </p>
                        </td>
                        <td className="px-4 py-3.5 text-right text-xs text-slate-700 tabular-nums">
                          {Number(b.unitCost).toFixed(2)}
                        </td>
                        <td className="px-4 py-3.5 text-right font-bold text-navy-900 tabular-nums">
                          {b.quantityOnHand}
                          <span className="ml-1 text-[11px] font-normal text-slate-500">{b.unitOfMeasure}</span>
                        </td>
                        <td className="px-4 py-3.5">
                          <StatusBadge label={displayStatus} tone={toneForSeverity(displayStatus)} dot />
                        </td>
                        {canMutateStock && (
                          <td className="px-4 py-3.5 text-right">
                            <div className="inline-flex items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() => openAdjustModal(b)}
                                className="inline-flex items-center gap-1 rounded-md border border-slate-300 bg-white px-2.5 py-1 text-xs font-semibold text-navy-900 hover:bg-slate-50"
                              >
                                <SlidersHorizontal className="h-3 w-3" />
                                Adjust
                              </button>
                              {b.daysRemaining <= 0 && b.quantityOnHand > 0 && (
                                <button
                                  type="button"
                                  onClick={() => handleWriteOff(b)}
                                  disabled={writeOffMutation.isPending}
                                  className="inline-flex items-center gap-1 rounded-md border border-red-200 bg-red-50 px-2.5 py-1 text-xs font-semibold text-red-700 hover:bg-red-100"
                                >
                                  <Trash2 className="h-3 w-3" />
                                  Write Off
                                </button>
                              )}
                            </div>
                          </td>
                        )}
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {activeTab === 'SUMMARY' && (
        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-3 font-semibold">Hospital</th>
                  <th className="px-4 py-3 font-semibold">Medicine</th>
                  <th className="px-4 py-3 text-right font-semibold">Usable Qty</th>
                  <th className="px-4 py-3 text-right font-semibold">Expiring &le;45d</th>
                  <th className="px-4 py-3 text-right font-semibold">Expired Qty</th>
                  <th className="px-4 py-3 text-right font-semibold">Safety Stock</th>
                  <th className="px-4 py-3 text-right font-semibold">Health</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {summaryLoading ? (
                  <tr>
                    <td colSpan={7} className="px-4 py-8 text-center text-sm text-slate-500">
                      Computing summary...
                    </td>
                  </tr>
                ) : (
                  summary.map((s) => (
                    <tr key={`${s.hospitalId}-${s.medicineId}`} className="hover:bg-slate-50">
                      <td className="px-4 py-3.5 text-xs font-semibold text-navy-900">{s.hospitalName}</td>
                      <td className="px-4 py-3.5">
                        <p className="font-semibold text-navy-900">{s.medicineName}</p>
                        <p className="text-xs text-slate-500">{s.medicineCode}</p>
                      </td>
                      <td className="px-4 py-3.5 text-right font-bold text-navy-900 tabular-nums">
                        {s.usableStockQty}
                      </td>
                      <td className="px-4 py-3.5 text-right font-semibold text-amber-700 tabular-nums">
                        {s.expiringWithin45dQty}
                      </td>
                      <td className="px-4 py-3.5 text-right font-semibold text-red-600 tabular-nums">
                        {s.expiredStockQty}
                      </td>
                      <td className="px-4 py-3.5 text-right text-slate-600 tabular-nums">{s.safetyStockQty}</td>
                      <td className="px-4 py-3.5 text-right">
                        <StatusBadge
                          label={s.stockHealth}
                          tone={s.stockHealth === 'CRITICAL' ? 'red' : s.stockHealth === 'LOW' ? 'amber' : 'teal'}
                          dot
                        />
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {activeTab === 'LEDGER' && (
        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
          <div className="flex items-center justify-between border-b border-slate-200 px-5 py-3.5">
            <div className="flex items-center gap-2">
              <FileSpreadsheet className="h-4 w-4 text-teal-700" />
              <h3 className="text-sm font-bold text-navy-900">Immutable stock_movements Audit Ledger</h3>
            </div>
            <span className="text-xs text-slate-500">Hospital-isolated transactional history</span>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-3 font-semibold">Timestamp</th>
                  <th className="px-4 py-3 font-semibold">Hospital</th>
                  <th className="px-4 py-3 font-semibold">Medicine &amp; Batch</th>
                  <th className="px-4 py-3 font-semibold">Movement</th>
                  <th className="px-4 py-3 text-right font-semibold">Delta</th>
                  <th className="px-4 py-3 text-right font-semibold">Balance After</th>
                  <th className="px-4 py-3 font-semibold">Actor &amp; Notes</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {movementsLoading ? (
                  <tr>
                    <td colSpan={7} className="px-4 py-8 text-center text-sm text-slate-500">
                      Loading stock movements...
                    </td>
                  </tr>
                ) : movements.length === 0 ? (
                  <tr>
                    <td colSpan={7} className="px-4 py-8 text-center text-sm text-slate-500">
                      No stock movement records found.
                    </td>
                  </tr>
                ) : (
                  movements.map((m) => (
                    <tr key={m.id} className="hover:bg-slate-50">
                      <td className="px-4 py-3 text-xs text-slate-500 tabular-nums">
                        {new Date(m.createdAt).toLocaleString()}
                      </td>
                      <td className="px-4 py-3 text-xs font-semibold text-navy-900">{m.hospitalName}</td>
                      <td className="px-4 py-3 text-xs">
                        <p className="font-semibold text-navy-900">{m.medicineName}</p>
                        <p className="font-mono text-slate-500">{m.batchNumber}</p>
                      </td>
                      <td className="px-4 py-3">
                        <StatusBadge label={m.movementType} tone={m.quantityDelta > 0 ? 'teal' : 'navy'} />
                      </td>
                      <td
                        className={`px-4 py-3 text-right font-bold tabular-nums ${
                          m.quantityDelta > 0 ? 'text-teal-700' : 'text-red-700'
                        }`}
                      >
                        {m.quantityDelta > 0 ? `+${m.quantityDelta}` : m.quantityDelta}
                      </td>
                      <td className="px-4 py-3 text-right font-semibold text-navy-900 tabular-nums">
                        {m.balanceAfter}
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-600">
                        <p className="font-medium text-navy-900">
                          {m.performedByName} · {m.referenceCode ?? m.referenceType}
                        </p>
                        {m.notes && <p className="text-slate-500">{m.notes}</p>}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {activeTab === 'CONSUMPTION' && (
        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
          <div className="flex items-center justify-between border-b border-slate-200 px-5 py-3.5">
            <div className="flex items-center gap-2">
              <ArrowDownCircle className="h-4 w-4 text-teal-700" />
              <h3 className="text-sm font-bold text-navy-900">Daily Consumption History (FEFO Dispensing Log)</h3>
            </div>
            <span className="text-xs text-slate-500">
              Recorded via atomic /api/v1/consumption &amp; stock_movements
            </span>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-3 font-semibold">Date</th>
                  <th className="px-4 py-3 font-semibold">Hospital</th>
                  <th className="px-4 py-3 font-semibold">Medicine</th>
                  <th className="px-4 py-3 text-right font-semibold">Qty Consumed</th>
                  <th className="px-4 py-3 font-semibold">Ward / Dept</th>
                  <th className="px-4 py-3 font-semibold">Recorded By</th>
                  <th className="px-4 py-3 font-semibold">Notes</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {consumptionsLoading ? (
                  <tr>
                    <td colSpan={7} className="px-4 py-8 text-center text-sm text-slate-500">
                      Loading daily consumption records...
                    </td>
                  </tr>
                ) : consumptions.length === 0 ? (
                  <tr>
                    <td colSpan={7} className="px-4 py-8 text-center text-sm text-slate-500">
                      No daily consumption records match your current filters.
                    </td>
                  </tr>
                ) : (
                  consumptions.map((c) => (
                    <tr key={c.id} className="hover:bg-slate-50">
                      <td className="px-4 py-3 text-xs font-semibold text-navy-900 tabular-nums">
                        {c.consumptionDate}
                      </td>
                      <td className="px-4 py-3 text-xs font-semibold text-navy-900">{c.hospitalName}</td>
                      <td className="px-4 py-3 text-xs">
                        <p className="font-semibold text-navy-900">{c.medicineName}</p>
                        <p className="font-mono text-slate-500">{c.medicineCode}</p>
                      </td>
                      <td className="px-4 py-3 text-right font-bold text-red-700 tabular-nums">
                        -{c.quantityConsumed} <span className="text-[11px] font-normal text-slate-500">{c.unitOfMeasure}</span>
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-700">{c.wardOrDepartment ?? '—'}</td>
                      <td className="px-4 py-3 text-xs text-navy-900">{c.recordedByName}</td>
                      <td className="px-4 py-3 text-xs text-slate-500">{c.notes ?? '—'}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {(modalMode === 'OPENING_STOCK' || modalMode === 'PURCHASE_RECEIPT') && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
          <div className="w-full max-w-xl rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-lg font-bold text-navy-900">
                {modalMode === 'OPENING_STOCK' ? 'Record Opening Stock & Batch' : 'Record Purchase Receipt'}
              </h2>
              <button type="button" onClick={() => setModalMode(null)} className="text-slate-400 hover:text-slate-700">
                <X className="h-5 w-5" />
              </button>
            </div>
            <form onSubmit={handleIntakeSubmit} className="space-y-3">
              <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                <div className="sm:col-span-2">
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Medicine</label>
                  <select
                    required
                    value={intakeForm.medicineId}
                    onChange={(e) => setIntakeForm({ ...intakeForm, medicineId: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
                  >
                    {medicines.map((m) => (
                      <option key={m.id} value={String(m.id)}>
                        {m.medicineCode} — {m.genericName} {m.strength} ({m.dosageForm})
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Batch Number</label>
                  <input
                    type="text"
                    required
                    placeholder="BATCH-2026-001"
                    value={intakeForm.batchNumber}
                    onChange={(e) => setIntakeForm({ ...intakeForm, batchNumber: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Quantity</label>
                  <input
                    type="number"
                    min={1}
                    required
                    value={intakeForm.quantity}
                    onChange={(e) => setIntakeForm({ ...intakeForm, quantity: Number(e.target.value) })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Supplier Name</label>
                  <input
                    type="text"
                    required
                    placeholder="MedLine Distributors"
                    value={intakeForm.supplierName}
                    onChange={(e) => setIntakeForm({ ...intakeForm, supplierName: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Manufacturer Name</label>
                  <input
                    type="text"
                    required
                    placeholder="Sun Pharma"
                    value={intakeForm.manufacturerName}
                    onChange={(e) => setIntakeForm({ ...intakeForm, manufacturerName: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Manufacture Date</label>
                  <input
                    type="date"
                    required
                    max={todayStr}
                    value={intakeForm.manufactureDate}
                    onChange={(e) => setIntakeForm({ ...intakeForm, manufactureDate: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Expiry Date</label>
                  <input
                    type="date"
                    required
                    value={intakeForm.expiryDate}
                    onChange={(e) => setIntakeForm({ ...intakeForm, expiryDate: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Unit Cost</label>
                  <input
                    type="number"
                    min={0}
                    step="0.01"
                    required
                    value={intakeForm.unitCost}
                    onChange={(e) => setIntakeForm({ ...intakeForm, unitCost: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                {modalMode === 'PURCHASE_RECEIPT' && (
                  <div>
                    <label className="mb-1 block text-xs font-semibold text-navy-900">PO / GRN Reference</label>
                    <input
                      type="text"
                      placeholder="GRN-2026-102"
                      value={intakeForm.referenceCode}
                      onChange={(e) => setIntakeForm({ ...intakeForm, referenceCode: e.target.value })}
                      className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                    />
                  </div>
                )}
                <div className="sm:col-span-2">
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Notes</label>
                  <input
                    type="text"
                    placeholder="Optional receipt notes"
                    value={intakeForm.notes}
                    onChange={(e) => setIntakeForm({ ...intakeForm, notes: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
              </div>
              {modalError && (
                <div className="flex items-start gap-2 rounded-lg border border-red-200 bg-red-50 p-3 text-xs text-red-700">
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                  <span>{modalError}</span>
                </div>
              )}
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setModalMode(null)}
                  className="rounded-lg border border-slate-300 px-4 py-2 text-xs font-semibold text-slate-700"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={openingMutation.isPending || purchaseMutation.isPending}
                  className="rounded-lg bg-teal-600 px-4 py-2 text-xs font-semibold text-white hover:bg-teal-700"
                >
                  Submit &amp; Record Ledger
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {modalMode === 'CONSUMPTION' && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-lg font-bold text-navy-900">Record Consumption (FEFO)</h2>
              <button type="button" onClick={() => setModalMode(null)} className="text-slate-400 hover:text-slate-700">
                <X className="h-5 w-5" />
              </button>
            </div>
            <form onSubmit={handleConsumeSubmit} className="space-y-3">
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Medicine</label>
                <select
                  required
                  value={consumeForm.medicineId}
                  onChange={(e) => setConsumeForm({ ...consumeForm, medicineId: e.target.value, batchId: '' })}
                  className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
                >
                  {medicines.map((m) => (
                    <option key={m.id} value={String(m.id)}>
                      {m.genericName} {m.strength} ({m.dosageForm})
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Consumption Date</label>
                <input
                  type="date"
                  max={todayStr}
                  required
                  value={consumeForm.consumptionDate}
                  onChange={(e) => setConsumeForm({ ...consumeForm, consumptionDate: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Quantity Consumed</label>
                <input
                  type="number"
                  min={1}
                  required
                  value={consumeForm.quantityConsumed}
                  onChange={(e) => setConsumeForm({ ...consumeForm, quantityConsumed: Number(e.target.value) })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Ward / Department</label>
                <input
                  type="text"
                  value={consumeForm.wardOrDepartment}
                  onChange={(e) => setConsumeForm({ ...consumeForm, wardOrDepartment: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Notes</label>
                <input
                  type="text"
                  placeholder="Optional consumption notes"
                  value={consumeForm.notes}
                  onChange={(e) => setConsumeForm({ ...consumeForm, notes: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              {modalError && (
                <div className="flex items-start gap-2 rounded-lg border border-red-200 bg-red-50 p-3 text-xs text-red-700">
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                  <span>{modalError}</span>
                </div>
              )}
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setModalMode(null)}
                  className="rounded-lg border border-slate-300 px-4 py-2 text-xs font-semibold text-slate-700"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={consumptionMutation.isPending}
                  className="rounded-lg bg-navy-900 px-4 py-2 text-xs font-semibold text-white hover:bg-navy-800"
                >
                  Deduct FEFO Stock
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {modalMode === 'ADJUSTMENT' && adjustForm.batch && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
            <div className="mb-4 flex items-center justify-between">
              <div>
                <h2 className="text-lg font-bold text-navy-900">Stock Adjustment</h2>
                <p className="text-xs text-slate-500">
                  {adjustForm.batch.batchNumber} · Current Balance: {adjustForm.batch.quantityOnHand}
                </p>
              </div>
              <button type="button" onClick={() => setModalMode(null)} className="text-slate-400 hover:text-slate-700">
                <X className="h-5 w-5" />
              </button>
            </div>
            <form onSubmit={handleAdjustSubmit} className="space-y-3">
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">
                  Signed Quantity Delta (+ or −)
                </label>
                <input
                  type="number"
                  required
                  value={adjustForm.quantityDelta}
                  onChange={(e) => setAdjustForm({ ...adjustForm, quantityDelta: Number(e.target.value) })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Reason (Mandatory)</label>
                <input
                  type="text"
                  required
                  placeholder="e.g., Damaged ampoules during cycle count"
                  value={adjustForm.reason}
                  onChange={(e) => setAdjustForm({ ...adjustForm, reason: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              {modalError && (
                <div className="flex items-start gap-2 rounded-lg border border-red-200 bg-red-50 p-3 text-xs text-red-700">
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                  <span>{modalError}</span>
                </div>
              )}
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setModalMode(null)}
                  className="rounded-lg border border-slate-300 px-4 py-2 text-xs font-semibold text-slate-700"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={adjustmentMutation.isPending}
                  className="rounded-lg bg-navy-900 px-4 py-2 text-xs font-semibold text-white hover:bg-navy-800"
                >
                  Record Adjustment
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
