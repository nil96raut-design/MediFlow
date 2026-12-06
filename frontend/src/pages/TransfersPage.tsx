import {
  Ban,
  Camera,
  Check,
  ExternalLink,
  PackageCheck,
  Plus,
  QrCode,
  ShieldAlert,
  ShieldCheck,
  Truck,
  X,
  XCircle,
} from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useHospitalDirectory } from '../api/auth';
import { extractApiErrorMessage } from '../api/client';
import { useMedicines } from '../api/medicines';
import {
  useApproveTransfer,
  useCancelTransfer,
  useCreateTransfer,
  useDispatchTransfer,
  useReceiveTransfer,
  useRejectTransfer,
  useTransfers,
  useVerifyQrTransfer,
} from '../api/transfers';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { PageHeader } from '../components/PageHeader';
import { QrPreviewModal } from '../components/QrPreviewModal';
import { extractTransferTrackingCode, QrScannerModal } from '../components/QrScannerModal';
import { StatusBadge, toneForSeverity } from '../components/StatusBadge';
import type { LiveTransferItem, LiveTransferStatus, TransferPriority } from '../types/mediflow';

const STATUS_TABS: Array<LiveTransferStatus | 'ALL'> = [
  'ALL',
  'REQUESTED',
  'APPROVED',
  'DISPATCHED',
  'PARTIALLY_RECEIVED',
  'RECEIVED',
  'REJECTED',
  'CANCELLED',
];

export function TransfersPage() {
  const navigate = useNavigate();
  const { user } = useDemoAuth();
  const isNetworkAdmin = user?.role === 'NETWORK_ADMIN';
  const canCreate = user?.role !== 'ANALYST';

  const [tab, setTab] = useState<LiveTransferStatus | 'ALL'>('ALL');
  const [direction, setDirection] = useState<'ALL' | 'INCOMING' | 'OUTGOING'>('ALL');
  const [banner, setBanner] = useState<{ text: string; isError?: boolean } | null>(null);
  const [qrModalTransfer, setQrModalTransfer] = useState<LiveTransferItem | null>(null);
  const [scannerOpen, setScannerOpen] = useState(false);

  // New transfer request modal
  const [showCreateModal, setShowCreateModal] = useState(false);
  const [createForm, setCreateForm] = useState({
    donorHospitalId: '',
    receiverHospitalId: '',
    medicineId: '',
    requestedQty: 25,
    priority: 'HIGH' as TransferPriority,
    reason: '',
  });

  // Reject / Cancel modal
  const [reasonModal, setReasonModal] = useState<{
    mode: 'REJECT' | 'CANCEL';
    transfer: LiveTransferItem;
    reason: string;
  } | null>(null);

  // Partial / Full Receive modal
  const [receiveModal, setReceiveModal] = useState<{
    transfer: LiveTransferItem;
    quantityReceived: number;
    notes: string;
  } | null>(null);

  // QR Verify card state
  const [verifyInput, setVerifyInput] = useState('');
  const [verifyQty, setVerifyQty] = useState('');

  const { data: transfers = [], isLoading, isError, error } = useTransfers({
    status: tab,
    direction,
  });
  const { data: directoryHospitals = [] } = useHospitalDirectory(showCreateModal);
  const { data: medicines = [] } = useMedicines({ activeOnly: true });

  const createMutation = useCreateTransfer();
  const approveMutation = useApproveTransfer();
  const rejectMutation = useRejectTransfer();
  const cancelMutation = useCancelTransfer();
  const dispatchMutation = useDispatchTransfer();
  const receiveMutation = useReceiveTransfer();
  const verifyQrMutation = useVerifyQrTransfer();

  const openCreateModal = () => {
    const defaultReceiver = user?.hospitalId ? String(user.hospitalId) : directoryHospitals[0] ? String(directoryHospitals[0].id) : '';
    const defaultDonor = directoryHospitals.find((h) => String(h.id) !== defaultReceiver);
    setCreateForm({
      donorHospitalId: defaultDonor ? String(defaultDonor.id) : '',
      receiverHospitalId: defaultReceiver,
      medicineId: medicines[0] ? String(medicines[0].id) : '',
      requestedQty: 25,
      priority: 'HIGH',
      reason: 'Inter-hospital emergency replenishment',
    });
    setShowCreateModal(true);
  };

  const handleCreateSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      const created = await createMutation.mutateAsync({
        donorHospitalId: Number(createForm.donorHospitalId),
        receiverHospitalId: Number(createForm.receiverHospitalId),
        medicineId: Number(createForm.medicineId),
        requestedQty: Number(createForm.requestedQty),
        priority: createForm.priority,
        reason: createForm.reason || undefined,
      });
      setShowCreateModal(false);
      setBanner({
        text: `Transfer request ${created.transferNumber} (${created.requestedQty} units) created in REQUESTED status. Donor stock unchanged.`,
      });
    } catch (err) {
      setBanner({ text: extractApiErrorMessage(err), isError: true });
    }
  };

  const handleApprove = async (t: LiveTransferItem) => {
    setBanner(null);
    try {
      const updated = await approveMutation.mutateAsync(t.id);
      setBanner({
        text: `${updated.transferNumber} APPROVED (opaque code ${updated.qrPayload?.trackingCode ?? 'generated'}). Donor inventory still unchanged until dispatch.`,
      });
    } catch (err) {
      setBanner({ text: extractApiErrorMessage(err), isError: true });
    }
  };

  const handleReasonSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reasonModal) return;
    setBanner(null);
    try {
      if (reasonModal.mode === 'REJECT') {
        const res = await rejectMutation.mutateAsync({
          id: reasonModal.transfer.id,
          rejectionReason: reasonModal.reason,
        });
        setBanner({ text: `${res.transferNumber} REJECTED.` });
      } else {
        const res = await cancelMutation.mutateAsync({
          id: reasonModal.transfer.id,
          reason: reasonModal.reason,
        });
        setBanner({ text: `${res.transferNumber} CANCELLED without touching inventory.` });
      }
      setReasonModal(null);
    } catch (err) {
      setBanner({ text: extractApiErrorMessage(err), isError: true });
    }
  };

  const handleDispatch = async (t: LiveTransferItem) => {
    setBanner(null);
    try {
      const res = await dispatchMutation.mutateAsync({
        id: t.id,
        trackingCode: t.qrPayload?.trackingCode,
      });
      setBanner({
        text: `${res.transferNumber} DISPATCHED (${res.dispatchedQty} units across ${res.allocatedBatches.length} FEFO batch(es)). Donor inventory deducted & tracking code ${res.qrPayload?.trackingCode ?? ''} verified.`,
      });
    } catch (err) {
      setBanner({ text: extractApiErrorMessage(err), isError: true });
    }
  };

  const handleReceiveSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!receiveModal) return;
    setBanner(null);
    try {
      const res = await receiveMutation.mutateAsync({
        id: receiveModal.transfer.id,
        payload: {
          quantityReceived: Number(receiveModal.quantityReceived),
          notes: receiveModal.notes || undefined,
        },
      });
      setReceiveModal(null);
      setBanner({
        text: `${res.transferNumber} → ${res.status}: cumulative received ${res.receivedQty} / ${res.dispatchedQty} units. Receiver inventory credited atomically.`,
      });
    } catch (err) {
      setBanner({ text: extractApiErrorMessage(err), isError: true });
    }
  };

  const handleVerifyQr = async () => {
    setBanner(null);
    const trimmed = verifyInput.trim();
    if (!trimmed) {
      setBanner({
        text: 'Scan a transfer QR or enter an opaque transfer code (MFT-...) before verifying.',
        isError: true,
      });
      return;
    }
    try {
      const parsedQty = verifyQty ? Number(verifyQty) : undefined;
      let res: LiveTransferItem;

      if (trimmed.startsWith('{')) {
        const parsed = JSON.parse(trimmed) as {
          trackingCode?: string;
          transferNumber?: string;
          qrToken?: string;
          signature?: string;
        };
        if (parsed.trackingCode) {
          res = await verifyQrMutation.mutateAsync({
            trackingCode: parsed.trackingCode,
            quantityReceived: parsedQty,
          });
        } else if (parsed.transferNumber && parsed.qrToken && parsed.signature) {
          res = await verifyQrMutation.mutateAsync({
            transferNumber: parsed.transferNumber,
            qrToken: parsed.qrToken,
            signature: parsed.signature,
            quantityReceived: parsedQty,
          });
        } else {
          setBanner({
            text: 'Provide an opaque tracking code or valid verification payload.',
            isError: true,
          });
          return;
        }
      } else {
        const extractedCode = extractTransferTrackingCode(trimmed);
        res = await verifyQrMutation.mutateAsync({
          trackingCode: extractedCode,
          quantityReceived: parsedQty,
        });
      }

      setVerifyInput('');
      setVerifyQty('');
      setBanner({
        text: `Receipt Verified (${res.transferNumber}): ${res.receivedQty}/${res.dispatchedQty} received (${res.status}). Receiver batches & TRANSFER_RECEIPT_IN ledger updated.`,
      });
    } catch (err) {
      setBanner({
        text: err instanceof SyntaxError ? 'Invalid QR verification input.' : extractApiErrorMessage(err),
        isError: true,
      });
    }
  };

  return (
    <div>
      <PageHeader
        title="Transfer Approval, QR Tracking & Verification"
        description="Transactional workflow: REQUESTED → APPROVED (opaque QR code) → DISPATCHED (FEFO deduction) → PARTIALLY_RECEIVED / RECEIVED (receiver stock credit)."
        demoLabel="Live Backend Connected (/api/v1/transfers)"
        actions={
          <div className="flex flex-wrap gap-2">
            <button
              data-testid="open-qr-scanner-btn"
              type="button"
              onClick={() => setScannerOpen(true)}
              className="inline-flex items-center gap-1.5 rounded-lg border border-teal-300 bg-teal-50 px-3.5 py-2 text-xs font-semibold text-teal-800 hover:bg-teal-100"
            >
              <Camera className="h-3.5 w-3.5" />
              Scan QR / Enter Code
            </button>
            {canCreate && (
              <button
                type="button"
                onClick={openCreateModal}
                className="inline-flex items-center gap-1.5 rounded-lg bg-navy-900 px-3.5 py-2 text-xs font-semibold text-white shadow-sm hover:bg-navy-800"
              >
                <Plus className="h-3.5 w-3.5" />
                New Transfer Request
              </button>
            )}
          </div>
        }
      />

      {banner && (
        <div
          className={`mb-4 flex items-center justify-between rounded-xl border px-4 py-3 text-xs font-medium ${
            banner.isError
              ? 'border-red-200 bg-red-50 text-red-800'
              : 'border-teal-200 bg-teal-50 text-teal-900'
          }`}
        >
          <span>{banner.text}</span>
          <button type="button" onClick={() => setBanner(null)} className="opacity-70 hover:opacity-100">
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-1.5">
          {STATUS_TABS.map((status) => (
            <button
              key={status}
              type="button"
              onClick={() => setTab(status)}
              className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                tab === status
                  ? 'bg-navy-900 text-white shadow-sm'
                  : 'border border-slate-200 bg-white text-slate-600 hover:bg-slate-50'
              }`}
            >
              {status === 'ALL' ? 'All' : status}
            </button>
          ))}
        </div>

        {!isNetworkAdmin && (
          <select
            aria-label="Filter transfer direction"
            value={direction}
            onChange={(e) => setDirection(e.target.value as 'ALL' | 'INCOMING' | 'OUTGOING')}
            className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-navy-900"
          >
            <option value="ALL">All Directions</option>
            <option value="INCOMING">Incoming (Receiver)</option>
            <option value="OUTGOING">Outgoing (Donor)</option>
          </select>
        )}
      </div>

      {isError && (
        <div className="mb-4 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          {extractApiErrorMessage(error)}
        </div>
      )}

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm lg:col-span-2">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-3 font-semibold">Transfer #</th>
                  <th className="px-4 py-3 font-semibold">Donor → Receiver</th>
                  <th className="px-4 py-3 font-semibold">Medicine &amp; Batches</th>
                  <th className="px-4 py-3 text-right font-semibold">Qty Progress</th>
                  <th className="px-4 py-3 font-semibold">Status</th>
                  <th className="px-4 py-3 text-right font-semibold">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {isLoading ? (
                  <tr>
                    <td colSpan={6} className="px-4 py-8 text-center text-sm text-slate-500">
                      Loading transfers...
                    </td>
                  </tr>
                ) : transfers.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="px-4 py-8 text-center text-sm text-slate-500">
                      No transfers match your current filters.
                    </td>
                  </tr>
                ) : (
                  transfers.map((t) => {
                    const isDonorAdmin = user?.role === 'HOSPITAL_ADMIN' && user.hospitalId === t.donorHospitalId;
                    const isDonorOp =
                      (user?.role === 'PHARMACIST' || user?.role === 'HOSPITAL_ADMIN') &&
                      user.hospitalId === t.donorHospitalId;
                    const isReceiverOp =
                      (user?.role === 'PHARMACIST' || user?.role === 'HOSPITAL_ADMIN') &&
                      user.hospitalId === t.receiverHospitalId;
                    const canCancel =
                      (t.status === 'REQUESTED' || t.status === 'APPROVED') &&
                      (user?.role === 'NETWORK_ADMIN' ||
                        (user?.role === 'HOSPITAL_ADMIN' &&
                          (user.hospitalId === t.donorHospitalId || user.hospitalId === t.receiverHospitalId)));

                    return (
                      <tr key={t.id} className="hover:bg-slate-50">
                        <td className="px-4 py-3.5 font-mono text-xs font-bold text-navy-900">
                          {t.transferNumber}
                          {t.qrPayload?.trackingCode && (
                            <p className="mt-0.5 text-[11px] font-semibold text-teal-700">
                              {t.qrPayload.trackingCode}
                            </p>
                          )}
                          <div className="mt-1">
                            <StatusBadge label={t.priority} tone={toneForSeverity(t.priority)} />
                          </div>
                        </td>
                        <td className="px-4 py-3.5 text-xs">
                          <p className="font-semibold text-navy-900">{t.donorHospitalName}</p>
                          <p className="text-slate-500">→ {t.receiverHospitalName}</p>
                        </td>
                        <td className="px-4 py-3.5 text-xs">
                          <p className="font-semibold text-navy-900">{t.medicineName}</p>
                          <p className="font-mono text-[11px] text-slate-500">{t.medicineCode}</p>
                          {t.allocatedBatches.length > 0 && (
                            <p className="mt-0.5 text-[11px] text-teal-700">
                              {t.allocatedBatches
                                .map((b) => `${b.batchNumber} (${b.quantityReceived}/${b.quantityAllocated})`)
                                .join(', ')}
                            </p>
                          )}
                          {t.rejectionReason && (
                            <p className="mt-0.5 text-[11px] text-red-600">Rejected: {t.rejectionReason}</p>
                          )}
                        </td>
                        <td className="px-4 py-3.5 text-right text-xs tabular-nums">
                          <p className="font-bold text-navy-900">
                            {t.dispatchedQty !== null ? `${t.receivedQty} / ${t.dispatchedQty}` : t.requestedQty}{' '}
                            <span className="font-normal text-slate-500">{t.unitOfMeasure}</span>
                          </p>
                          {t.dispatchedQty !== null && t.remainingQty > 0 && (
                            <p className="text-[11px] text-amber-700">{t.remainingQty} remaining</p>
                          )}
                        </td>
                        <td className="px-4 py-3.5">
                          <StatusBadge label={t.status} tone={toneForSeverity(t.status)} dot />
                        </td>
                        <td className="px-4 py-3.5 text-right">
                          <div className="flex flex-wrap justify-end gap-1.5">
                            {t.status === 'REQUESTED' && isDonorAdmin && (
                              <>
                                <button
                                  type="button"
                                  onClick={() => handleApprove(t)}
                                  disabled={approveMutation.isPending}
                                  className="inline-flex items-center gap-1 rounded-lg bg-teal-600 px-2.5 py-1.5 text-xs font-semibold text-white hover:bg-teal-700"
                                >
                                  <Check className="h-3.5 w-3.5" />
                                  Approve
                                </button>
                                <button
                                  type="button"
                                  onClick={() =>
                                    setReasonModal({
                                      mode: 'REJECT',
                                      transfer: t,
                                      reason: 'Donor protected stock reserve needed locally',
                                    })
                                  }
                                  className="inline-flex items-center gap-1 rounded-lg border border-red-200 bg-red-50 px-2 py-1.5 text-xs font-semibold text-red-700 hover:bg-red-100"
                                >
                                  <XCircle className="h-3.5 w-3.5" />
                                  Reject
                                </button>
                              </>
                            )}

                            {t.status === 'APPROVED' && isDonorOp && (
                              <button
                                type="button"
                                onClick={() => handleDispatch(t)}
                                disabled={dispatchMutation.isPending}
                                className="inline-flex items-center gap-1 rounded-lg bg-navy-900 px-2.5 py-1.5 text-xs font-semibold text-white hover:bg-navy-800"
                              >
                                <Truck className="h-3.5 w-3.5" />
                                Dispatch FEFO
                              </button>
                            )}

                            {(t.status === 'DISPATCHED' || t.status === 'PARTIALLY_RECEIVED') && isReceiverOp && (
                              <button
                                type="button"
                                onClick={() =>
                                  setReceiveModal({
                                    transfer: t,
                                    quantityReceived: t.remainingQty,
                                    notes: '',
                                  })
                                }
                                className="inline-flex items-center gap-1 rounded-lg bg-teal-600 px-2.5 py-1.5 text-xs font-semibold text-white hover:bg-teal-700"
                              >
                                <PackageCheck className="h-3.5 w-3.5" />
                                Receive
                              </button>
                            )}

                            {t.qrPayload && (
                              <>
                                <button
                                  type="button"
                                  onClick={() => setQrModalTransfer(t)}
                                  className="inline-flex items-center gap-1 rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs font-semibold text-navy-900 hover:bg-slate-50"
                                >
                                  <QrCode className="h-3.5 w-3.5" />
                                  QR
                                </button>
                                <Link
                                  to={t.qrPayload.trackingPath}
                                  className="inline-flex items-center gap-1 rounded-lg border border-teal-200 bg-teal-50 px-2.5 py-1.5 text-xs font-semibold text-teal-800 hover:bg-teal-100"
                                >
                                  <ExternalLink className="h-3.5 w-3.5" />
                                  Track
                                </Link>
                              </>
                            )}

                            {canCancel && (
                              <button
                                type="button"
                                onClick={() =>
                                  setReasonModal({
                                    mode: 'CANCEL',
                                    transfer: t,
                                    reason: 'Cancelled prior to dispatch',
                                  })
                                }
                                className="inline-flex items-center gap-1 rounded-lg border border-slate-300 bg-white px-2 py-1.5 text-xs font-semibold text-slate-600 hover:bg-slate-100"
                                title="Cancel eligible transfer"
                              >
                                <Ban className="h-3.5 w-3.5" />
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </div>

        {/* Receiver QR & Manual Code Verification Panel */}
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-teal-700">
            <ShieldCheck className="h-4 w-4" />
            QR &amp; Code Verification
          </div>
          <h2 className="mt-1 text-base font-bold text-navy-900">Verify &amp; Credit Shipment</h2>
          <p className="mt-1 text-xs text-slate-500">
            Scan a shipment QR code via browser camera or enter the opaque transfer code (e.g. MFT-XXXX-XXXX-XXXX)
            to open the tracking screen or confirm receipt immediately.
          </p>

          <button
            type="button"
            onClick={() => setScannerOpen(true)}
            className="mt-3 inline-flex w-full items-center justify-center gap-2 rounded-lg border border-teal-300 bg-teal-50 px-3.5 py-2 text-xs font-semibold text-teal-800 hover:bg-teal-100"
          >
            <Camera className="h-4 w-4" />
            Open Camera QR Scanner
          </button>

          <div className="mt-3">
            <label className="mb-1 block text-xs font-semibold text-navy-900">
              Manual Transfer Code / Tracking URL
            </label>
            <input
              data-testid="panel-verify-code-input"
              type="text"
              value={verifyInput}
              onChange={(e) => setVerifyInput(e.target.value)}
              placeholder="e.g. MFT-7X9K-2P4Q-8M3R or /transfers/track/MFT-..."
              className="w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-navy-900 focus:border-teal-600 focus:outline-none"
            />
          </div>

          <div className="mt-2.5">
            <label className="mb-1 block text-xs font-semibold text-navy-900">
              Quantity Received (optional — leave blank for full remaining)
            </label>
            <input
              data-testid="panel-verify-qty-input"
              type="number"
              min={1}
              placeholder="All remaining dispatched units"
              value={verifyQty}
              onChange={(e) => setVerifyQty(e.target.value)}
              className="w-full rounded-lg border border-slate-300 px-3 py-1.5 text-xs text-navy-900"
            />
          </div>

          <div className="mt-3 flex flex-col gap-2">
            <button
              data-testid="panel-verify-receipt-btn"
              type="button"
              onClick={handleVerifyQr}
              disabled={verifyQrMutation.isPending}
              className="w-full rounded-lg bg-navy-900 px-4 py-2 text-xs font-semibold text-white hover:bg-navy-800 disabled:opacity-60"
            >
              Verify Receipt via Code
            </button>
            <button
              data-testid="panel-open-tracking-btn"
              type="button"
              onClick={() => {
                const resolved = extractTransferTrackingCode(verifyInput);
                navigate(resolved ? `/transfers/track/${encodeURIComponent(resolved)}` : '/transfers/track');
              }}
              className="w-full rounded-lg border border-slate-300 bg-white px-4 py-2 text-xs font-semibold text-navy-900 hover:bg-slate-50"
            >
              Open Full Tracking Screen
            </button>
          </div>

          <div className="mt-3 flex items-start gap-2 rounded-lg border border-slate-200 bg-slate-50 p-3 text-[11px] text-slate-600">
            <ShieldAlert className="mt-0.5 h-3.5 w-3.5 shrink-0 text-teal-700" />
            <span>
              Opaque codes reveal zero inventory contents in the QR string. Protected by hospital isolation,
              idempotency keys, and row locking.
            </span>
          </div>
        </div>
      </div>

      {/* Create Transfer Request Modal */}
      {showCreateModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-lg font-bold text-navy-900">Create Transfer Request</h2>
              <button type="button" onClick={() => setShowCreateModal(false)} className="text-slate-400 hover:text-slate-700">
                <X className="h-5 w-5" />
              </button>
            </div>
            <form onSubmit={handleCreateSubmit} className="space-y-3">
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Donor Hospital</label>
                <select
                  required
                  value={createForm.donorHospitalId}
                  onChange={(e) => setCreateForm({ ...createForm, donorHospitalId: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
                >
                  <option value="">Select Donor Hospital</option>
                  {directoryHospitals.map((h) => (
                    <option key={h.id} value={String(h.id)}>
                      {h.name} ({h.city})
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Destination Hospital</label>
                <select
                  required
                  value={createForm.receiverHospitalId}
                  onChange={(e) => setCreateForm({ ...createForm, receiverHospitalId: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
                >
                  <option value="">Select Destination Hospital</option>
                  {directoryHospitals.map((h) => (
                    <option key={h.id} value={String(h.id)}>
                      {h.name} ({h.city})
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Medicine</label>
                <select
                  required
                  value={createForm.medicineId}
                  onChange={(e) => setCreateForm({ ...createForm, medicineId: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
                >
                  {medicines.map((m) => (
                    <option key={m.id} value={String(m.id)}>
                      {m.genericName} {m.strength} ({m.dosageForm})
                    </option>
                  ))}
                </select>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Requested Qty</label>
                  <input
                    type="number"
                    min={1}
                    required
                    value={createForm.requestedQty}
                    onChange={(e) => setCreateForm({ ...createForm, requestedQty: Number(e.target.value) })}
                    className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-navy-900">Priority</label>
                  <select
                    value={createForm.priority}
                    onChange={(e) => setCreateForm({ ...createForm, priority: e.target.value as TransferPriority })}
                    className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
                  >
                    <option value="EMERGENCY">EMERGENCY</option>
                    <option value="HIGH">HIGH</option>
                    <option value="NORMAL">NORMAL</option>
                  </select>
                </div>
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Reason</label>
                <input
                  type="text"
                  value={createForm.reason}
                  onChange={(e) => setCreateForm({ ...createForm, reason: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setShowCreateModal(false)}
                  className="rounded-lg border border-slate-300 px-4 py-2 text-xs font-semibold text-slate-700"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={createMutation.isPending}
                  className="rounded-lg bg-navy-900 px-4 py-2 text-xs font-semibold text-white hover:bg-navy-800"
                >
                  Submit Request
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Receive / Partial Receipt Modal */}
      {receiveModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-lg font-bold text-navy-900">
                Record Receipt — {receiveModal.transfer.transferNumber}
              </h2>
              <button type="button" onClick={() => setReceiveModal(null)} className="text-slate-400 hover:text-slate-700">
                <X className="h-5 w-5" />
              </button>
            </div>
            <p className="mb-3 text-xs text-slate-600">
              Remaining to receive: <strong>{receiveModal.transfer.remainingQty}</strong> of{' '}
              {receiveModal.transfer.dispatchedQty} {receiveModal.transfer.unitOfMeasure}. Entering a smaller quantity records a <strong>PARTIALLY_RECEIVED</strong> installment.
            </p>
            <form onSubmit={handleReceiveSubmit} className="space-y-3">
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Quantity Received</label>
                <input
                  type="number"
                  min={1}
                  max={receiveModal.transfer.remainingQty}
                  required
                  value={receiveModal.quantityReceived}
                  onChange={(e) =>
                    setReceiveModal({ ...receiveModal, quantityReceived: Number(e.target.value) })
                  }
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Receipt Notes</label>
                <input
                  type="text"
                  placeholder="Optional carton / cold-chain check notes"
                  value={receiveModal.notes}
                  onChange={(e) => setReceiveModal({ ...receiveModal, notes: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setReceiveModal(null)}
                  className="rounded-lg border border-slate-300 px-4 py-2 text-xs font-semibold text-slate-700"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={receiveMutation.isPending}
                  className="rounded-lg bg-teal-600 px-4 py-2 text-xs font-semibold text-white hover:bg-teal-700"
                >
                  Confirm &amp; Credit Stock
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Reject / Cancel Reason Modal */}
      {reasonModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-lg font-bold text-navy-900">
                {reasonModal.mode === 'REJECT' ? 'Reject Transfer' : 'Cancel Transfer'} — {reasonModal.transfer.transferNumber}
              </h2>
              <button type="button" onClick={() => setReasonModal(null)} className="text-slate-400 hover:text-slate-700">
                <X className="h-5 w-5" />
              </button>
            </div>
            <form onSubmit={handleReasonSubmit} className="space-y-3">
              <div>
                <label className="mb-1 block text-xs font-semibold text-navy-900">Reason</label>
                <input
                  type="text"
                  required
                  value={reasonModal.reason}
                  onChange={(e) => setReasonModal({ ...reasonModal, reason: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setReasonModal(null)}
                  className="rounded-lg border border-slate-300 px-4 py-2 text-xs font-semibold text-slate-700"
                >
                  Close
                </button>
                <button
                  type="submit"
                  className={`rounded-lg px-4 py-2 text-xs font-semibold text-white ${
                    reasonModal.mode === 'REJECT' ? 'bg-red-600 hover:bg-red-700' : 'bg-navy-900 hover:bg-navy-800'
                  }`}
                >
                  Confirm
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      <QrPreviewModal transfer={qrModalTransfer} onClose={() => setQrModalTransfer(null)} />
      <QrScannerModal
        open={scannerOpen}
        onClose={() => setScannerOpen(false)}
        onResolvedCode={(code) => navigate(`/transfers/track/${encodeURIComponent(code)}`)}
      />
    </div>
  );
}
