import React, { useState } from 'react';
import { AlertCircle, Edit3, Pill, Plus, PowerOff, Search, X } from 'lucide-react';
import { extractApiErrorMessage } from '../api/client';
import {
  useCreateMedicine,
  useDeactivateMedicine,
  useMedicines,
  useUpdateMedicine,
} from '../api/medicines';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { PageHeader } from '../components/PageHeader';
import { StatusBadge, toneForSeverity } from '../components/StatusBadge';
import type { MedicineItem, StorageType } from '../types/mediflow';

interface MedicineFormState {
  medicineCode: string;
  genericName: string;
  brandName: string;
  dosageForm: string;
  strength: string;
  unitOfMeasure: string;
  category: string;
  storageType: StorageType;
  defaultSafetyStockQty: number;
  minShelfLifeDays: number;
  active: boolean;
}

const INITIAL_FORM: MedicineFormState = {
  medicineCode: '',
  genericName: '',
  brandName: '',
  dosageForm: 'TABLET',
  strength: '',
  unitOfMeasure: 'TABLETS',
  category: 'Antibiotic',
  storageType: 'AMBIENT',
  defaultSafetyStockQty: 100,
  minShelfLifeDays: 15,
  active: true,
};

export function MedicinesPage() {
  const { user } = useDemoAuth();
  const isNetworkAdmin = user?.role === 'NETWORK_ADMIN';

  const [query, setQuery] = useState('');
  const [storage, setStorage] = useState<StorageType | 'ALL'>('ALL');
  const [activeOnly, setActiveOnly] = useState(false);

  const [modalOpen, setModalOpen] = useState(false);
  const [editingMedicine, setEditingMedicine] = useState<MedicineItem | null>(null);
  const [form, setForm] = useState<MedicineFormState>(INITIAL_FORM);
  const [formError, setFormError] = useState<string | null>(null);

  const { data: medicines = [], isLoading, isError, error } = useMedicines({
    q: query,
    storageType: storage,
    activeOnly,
  });

  const createMutation = useCreateMedicine();
  const updateMutation = useUpdateMedicine();
  const deactivateMutation = useDeactivateMedicine();

  const openCreateModal = () => {
    setEditingMedicine(null);
    setForm(INITIAL_FORM);
    setFormError(null);
    setModalOpen(true);
  };

  const openEditModal = (med: MedicineItem) => {
    setEditingMedicine(med);
    setForm({
      medicineCode: med.medicineCode,
      genericName: med.genericName,
      brandName: med.brandName,
      dosageForm: med.dosageForm,
      strength: med.strength,
      unitOfMeasure: med.unitOfMeasure,
      category: med.category,
      storageType: med.storageType,
      defaultSafetyStockQty: med.defaultSafetyStockQty,
      minShelfLifeDays: med.minShelfLifeDays,
      active: med.active,
    });
    setFormError(null);
    setModalOpen(true);
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);
    try {
      if (editingMedicine) {
        await updateMutation.mutateAsync({
          id: editingMedicine.id,
          payload: {
            genericName: form.genericName,
            brandName: form.brandName,
            dosageForm: form.dosageForm,
            strength: form.strength,
            unitOfMeasure: form.unitOfMeasure,
            category: form.category,
            storageType: form.storageType,
            defaultSafetyStockQty: Number(form.defaultSafetyStockQty),
            minShelfLifeDays: Number(form.minShelfLifeDays),
            active: form.active,
          },
        });
      } else {
        await createMutation.mutateAsync({
          medicineCode: form.medicineCode,
          genericName: form.genericName,
          brandName: form.brandName,
          dosageForm: form.dosageForm,
          strength: form.strength,
          unitOfMeasure: form.unitOfMeasure,
          category: form.category,
          storageType: form.storageType,
          defaultSafetyStockQty: Number(form.defaultSafetyStockQty),
          minShelfLifeDays: Number(form.minShelfLifeDays),
        });
      }
      setModalOpen(false);
    } catch (err) {
      setFormError(extractApiErrorMessage(err));
    }
  };

  const handleDeactivate = async (med: MedicineItem) => {
    await deactivateMutation.mutateAsync(med.id);
  };

  return (
    <div>
      <PageHeader
        title="Canonical Medicine Catalog"
        description="Live Spring Boot & Flyway catalog enforcing exact medicine identity (generic name + dosage form + strength + unit)."
        demoLabel="Live Backend Connected (/api/v1/medicines)"
        actions={
          isNetworkAdmin ? (
            <button
              type="button"
              onClick={openCreateModal}
              className="inline-flex items-center gap-1.5 rounded-lg bg-navy-900 px-3.5 py-2 text-xs font-semibold text-white shadow-sm hover:bg-navy-800"
            >
              <Plus className="h-4 w-4" />
              Add Medicine
            </button>
          ) : (
            <StatusBadge label="Read-Only (Network Admin edits catalog)" tone="navy" />
          )
        }
      />

      <div className="mb-5 flex flex-col gap-3 rounded-xl border border-slate-200 bg-white p-4 shadow-sm sm:flex-row sm:items-center">
        <div className="relative flex-1">
          <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
          <input
            type="text"
            placeholder="Search by generic name, brand, code, or category..."
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            className="w-full rounded-lg border border-slate-300 py-2 pl-9 pr-3 text-sm focus:border-teal-600 focus:outline-none"
          />
        </div>
        <select
          value={storage}
          onChange={(e) => setStorage(e.target.value as StorageType | 'ALL')}
          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-navy-900 focus:border-teal-600 focus:outline-none"
        >
          <option value="ALL">All Storage Conditions</option>
          <option value="AMBIENT">Ambient</option>
          <option value="COLD_CHAIN">Cold Chain (2–8°C)</option>
          <option value="CONTROLLED">Controlled</option>
        </select>
        <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-semibold text-slate-700">
          <input
            type="checkbox"
            checked={activeOnly}
            onChange={(e) => setActiveOnly(e.target.checked)}
            className="rounded border-slate-300 text-teal-600 focus:ring-teal-600"
          />
          Active only
        </label>
      </div>

      {isError && (
        <div className="mb-4 flex items-center gap-2 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          <AlertCircle className="h-4 w-4 shrink-0" />
          <span>{extractApiErrorMessage(error)}</span>
        </div>
      )}

      <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-3 font-semibold">Medicine Code</th>
                <th className="px-4 py-3 font-semibold">Canonical Identity &amp; Brand</th>
                <th className="px-4 py-3 font-semibold">Category</th>
                <th className="px-4 py-3 font-semibold">Storage</th>
                <th className="px-4 py-3 text-right font-semibold">Default Safety</th>
                <th className="px-4 py-3 text-right font-semibold">Min Shelf</th>
                <th className="px-4 py-3 font-semibold">Status</th>
                {isNetworkAdmin && <th className="px-4 py-3 text-right font-semibold">Actions</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {isLoading ? (
                <tr>
                  <td colSpan={isNetworkAdmin ? 8 : 7} className="px-4 py-8 text-center text-sm text-slate-500">
                    Loading master medicine catalog...
                  </td>
                </tr>
              ) : medicines.length === 0 ? (
                <tr>
                  <td colSpan={isNetworkAdmin ? 8 : 7} className="px-4 py-8 text-center text-sm text-slate-500">
                    No medicines match your current filter.
                  </td>
                </tr>
              ) : (
                medicines.map((m) => (
                  <tr key={m.id} className="hover:bg-slate-50">
                    <td className="px-4 py-3.5 font-mono text-xs font-semibold text-navy-900">{m.medicineCode}</td>
                    <td className="px-4 py-3.5">
                      <div className="flex items-center gap-2.5">
                        <Pill className="h-4 w-4 text-teal-600" />
                        <div>
                          <p className="font-semibold text-navy-900">
                            {m.genericName} {m.strength} ({m.dosageForm})
                          </p>
                          <p className="text-xs text-slate-500">
                            Brand: {m.brandName} · Unit: {m.unitOfMeasure}
                          </p>
                        </div>
                      </div>
                    </td>
                    <td className="px-4 py-3.5 text-xs font-medium text-slate-700">{m.category}</td>
                    <td className="px-4 py-3.5">
                      <StatusBadge
                        label={m.storageType}
                        tone={m.storageType === 'CONTROLLED' ? 'navy' : toneForSeverity(m.storageType)}
                      />
                    </td>
                    <td className="px-4 py-3.5 text-right font-semibold text-navy-900 tabular-nums">
                      {m.defaultSafetyStockQty}
                    </td>
                    <td className="px-4 py-3.5 text-right text-slate-600 tabular-nums">{m.minShelfLifeDays}d</td>
                    <td className="px-4 py-3.5">
                      <StatusBadge label={m.active ? 'ACTIVE' : 'INACTIVE'} tone={m.active ? 'teal' : 'slate'} dot />
                    </td>
                    {isNetworkAdmin && (
                      <td className="px-4 py-3.5 text-right">
                        <div className="inline-flex items-center gap-1.5">
                          <button
                            type="button"
                            onClick={() => openEditModal(m)}
                            className="inline-flex items-center gap-1 rounded-md border border-slate-300 bg-white px-2.5 py-1 text-xs font-semibold text-navy-900 hover:bg-slate-50"
                          >
                            <Edit3 className="h-3 w-3" />
                            Edit
                          </button>
                          {m.active && (
                            <button
                              type="button"
                              onClick={() => handleDeactivate(m)}
                              disabled={deactivateMutation.isPending}
                              className="inline-flex items-center gap-1 rounded-md border border-red-200 bg-red-50 px-2.5 py-1 text-xs font-semibold text-red-700 hover:bg-red-100"
                            >
                              <PowerOff className="h-3 w-3" />
                              Deactivate
                            </button>
                          )}
                        </div>
                      </td>
                    )}
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      {modalOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
          <div className="w-full max-w-xl rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-lg font-bold text-navy-900">
                {editingMedicine ? `Edit ${editingMedicine.medicineCode}` : 'Register Canonical Medicine'}
              </h2>
              <button
                type="button"
                onClick={() => setModalOpen(false)}
                className="rounded-lg p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            <form onSubmit={handleSubmit} className="space-y-3.5">
              <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Medicine Code</label>
                  <input
                    type="text"
                    required
                    disabled={Boolean(editingMedicine)}
                    placeholder="MED-AZIT-500-TAB"
                    value={form.medicineCode}
                    onChange={(e) => setForm({ ...form, medicineCode: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm disabled:bg-slate-100"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Category</label>
                  <input
                    type="text"
                    required
                    placeholder="Antibiotic"
                    value={form.category}
                    onChange={(e) => setForm({ ...form, category: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Generic Name</label>
                  <input
                    type="text"
                    required
                    placeholder="Azithromycin"
                    value={form.genericName}
                    onChange={(e) => setForm({ ...form, genericName: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Brand Name</label>
                  <input
                    type="text"
                    required
                    placeholder="Azithral 500"
                    value={form.brandName}
                    onChange={(e) => setForm({ ...form, brandName: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Dosage Form</label>
                  <input
                    type="text"
                    required
                    placeholder="TABLET"
                    value={form.dosageForm}
                    onChange={(e) => setForm({ ...form, dosageForm: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Strength</label>
                  <input
                    type="text"
                    required
                    placeholder="500mg"
                    value={form.strength}
                    onChange={(e) => setForm({ ...form, strength: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Unit of Measure</label>
                  <input
                    type="text"
                    required
                    placeholder="TABLETS"
                    value={form.unitOfMeasure}
                    onChange={(e) => setForm({ ...form, unitOfMeasure: e.target.value })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Storage Type</label>
                  <select
                    value={form.storageType}
                    onChange={(e) => setForm({ ...form, storageType: e.target.value as StorageType })}
                    className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
                  >
                    <option value="AMBIENT">AMBIENT</option>
                    <option value="COLD_CHAIN">COLD_CHAIN</option>
                    <option value="CONTROLLED">CONTROLLED</option>
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Default Safety Stock</label>
                  <input
                    type="number"
                    min={0}
                    required
                    value={form.defaultSafetyStockQty}
                    onChange={(e) => setForm({ ...form, defaultSafetyStockQty: Number(e.target.value) })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Min Shelf Life (Days)</label>
                  <input
                    type="number"
                    min={0}
                    required
                    value={form.minShelfLifeDays}
                    onChange={(e) => setForm({ ...form, minShelfLifeDays: Number(e.target.value) })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
              </div>

              {formError && (
                <div className="flex items-start gap-2 rounded-lg border border-red-200 bg-red-50 p-3 text-xs text-red-700">
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                  <span>{formError}</span>
                </div>
              )}

              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setModalOpen(false)}
                  className="rounded-lg border border-slate-300 px-4 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={createMutation.isPending || updateMutation.isPending}
                  className="rounded-lg bg-teal-600 px-4 py-2 text-xs font-semibold text-white hover:bg-teal-700 disabled:opacity-60"
                >
                  {editingMedicine ? 'Save Changes' : 'Create Medicine'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
