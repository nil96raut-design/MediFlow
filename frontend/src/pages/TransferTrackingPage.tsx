import {
  ArrowLeft,
  Camera,
  CheckCircle2,
  Clock,
  FileCheck2,
  PackageCheck,
  QrCode,
  Search,
  ShieldAlert,
  ShieldCheck,
  Truck,
  XCircle,
} from 'lucide-react';
import { useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { extractApiErrorMessage } from '../api/client';
import { useDispatchByCode, useReceiveByCode, useTrackTransfer } from '../api/transfers';
import { useDemoAuth } from '../auth/DemoAuthContext';
import { PageHeader } from '../components/PageHeader';
import { QrPreviewModal } from '../components/QrPreviewModal';
import { extractTransferTrackingCode, QrScannerModal } from '../components/QrScannerModal';
import { StatusBadge, toneForSeverity } from '../components/StatusBadge';

export function TransferTrackingPage() {
  const { code } = useParams<{ code?: string }>();
  const navigate = useNavigate();
  const { user } = useDemoAuth();

  const normalizedRouteCode = code ? extractTransferTrackingCode(code) : '';
  const [lookupInput, setLookupInput] = useState(normalizedRouteCode);
  const [scannerOpen, setScannerOpen] = useState(false);
  const [showQrModal, setShowQrModal] = useState(false);
  const [receiveQty, setReceiveQty] = useState('');
  const [receiveNotes, setReceiveNotes] = useState('');
  const [actionBanner, setActionBanner] = useState<{ text: string; isError?: boolean } | null>(null);

  const {
    data: transfer,
    isLoading,
    isError,
    error,
    refetch,
  } = useTrackTransfer(normalizedRouteCode || undefined);

  const dispatchByCodeMutation = useDispatchByCode();
  const receiveByCodeMutation = useReceiveByCode();

  useEffect(() => {
    setLookupInput(normalizedRouteCode);
    setActionBanner(null);
  }, [normalizedRouteCode]);

  useEffect(() => {
    if (transfer) {
      setReceiveQty(transfer.remainingQty > 0 ? String(transfer.remainingQty) : '');
    }
  }, [transfer?.id, transfer?.remainingQty]);

  const handleLookupSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const resolved = extractTransferTrackingCode(lookupInput);
    if (!resolved) return;
    navigate(`/transfers/track/${encodeURIComponent(resolved)}`);
  };

  const handleResolvedFromScanner = (resolvedCode: string) => {
    navigate(`/transfers/track/${encodeURIComponent(resolvedCode)}`);
  };

  const canDispatch =
    transfer &&
    transfer.status === 'APPROVED' &&
    (user?.role === 'PHARMACIST' || user?.role === 'HOSPITAL_ADMIN') &&
    user.hospitalId === transfer.donorHospitalId;

  const canReceive =
    transfer &&
    (transfer.status === 'DISPATCHED' || transfer.status === 'PARTIALLY_RECEIVED') &&
    (user?.role === 'PHARMACIST' || user?.role === 'HOSPITAL_ADMIN') &&
    user.hospitalId === transfer.receiverHospitalId;

  const handleVerifyDispatch = async () => {
    if (!transfer?.qrPayload?.trackingCode) return;
    setActionBanner(null);
    try {
      const updated = await dispatchByCodeMutation.mutateAsync(transfer.qrPayload.trackingCode);
      setActionBanner({
        text: `Dispatch verified for ${updated.transferNumber} (${updated.dispatchedQty} ${updated.unitOfMeasure}). Donor FEFO stock deducted & immutable TRANSFER_DISPATCH_OUT ledger recorded.`,
      });
      await refetch();
    } catch (err) {
      setActionBanner({ text: extractApiErrorMessage(err), isError: true });
    }
  };

  const handleVerifyReceipt = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!transfer?.qrPayload?.trackingCode) return;
    setActionBanner(null);
    try {
      const parsedQty = receiveQty.trim() ? Number(receiveQty) : undefined;
      const updated = await receiveByCodeMutation.mutateAsync({
        code: transfer.qrPayload.trackingCode,
        payload: {
          quantityReceived: parsedQty,
          notes: receiveNotes.trim() || undefined,
        },
      });
      setReceiveNotes('');
      setActionBanner({
        text: `Receipt verified (${updated.status}): cumulative ${updated.receivedQty}/${updated.dispatchedQty} ${updated.unitOfMeasure} credited to ${updated.receiverHospitalName}.`,
      });
      await refetch();
    } catch (err) {
      setActionBanner({ text: extractApiErrorMessage(err), isError: true });
    }
  };

  const progressPct =
    transfer && transfer.dispatchedQty && transfer.dispatchedQty > 0
      ? Math.min(100, Math.round((transfer.receivedQty / transfer.dispatchedQty) * 100))
      : transfer?.status === 'RECEIVED'
        ? 100
        : 0;

  return (
    <div>
      <PageHeader
        title="QR Transfer Tracking & Verification"
        description="Resolve an opaque MediFlow transfer code via camera QR scan or manual code entry to verify dispatch, record full/partial receipt, and inspect transfer history."
        demoLabel="Hospital-Isolated Tracking API"
        actions={
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => navigate('/transfers')}
              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs font-semibold text-navy-900 hover:bg-slate-50"
            >
              <ArrowLeft className="h-3.5 w-3.5" />
              All Transfers
            </button>
            <button
              type="button"
              onClick={() => setScannerOpen(true)}
              className="inline-flex items-center gap-1.5 rounded-lg bg-teal-600 px-3.5 py-2 text-xs font-semibold text-white shadow-sm hover:bg-teal-700"
            >
              <Camera className="h-3.5 w-3.5" />
              Scan Camera QR
            </button>
          </div>
        }
      />

      {/* Lookup / Manual Fallback Bar */}
      <form
        onSubmit={handleLookupSubmit}
        className="mb-6 flex flex-wrap items-center gap-3 rounded-xl border border-slate-200 bg-white p-4 shadow-sm"
      >
        <div className="relative flex-1 min-w-[260px]">
          <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
          <input
            data-testid="tracking-code-lookup-input"
            type="text"
            value={lookupInput}
            onChange={(e) => setLookupInput(e.target.value)}
            placeholder="Enter opaque transfer code (e.g. MFT-XXXX-XXXX-XXXX) or transfer #..."
            className="w-full rounded-lg border border-slate-200 py-2 pl-9 pr-3 font-mono text-xs text-navy-900 focus:border-teal-500 focus:outline-none"
          />
        </div>
        <button
          data-testid="tracking-code-lookup-submit"
          type="submit"
          className="rounded-lg bg-navy-900 px-4 py-2 text-xs font-semibold text-white hover:bg-navy-800"
        >
          Lookup Transfer
        </button>
      </form>

      {actionBanner && (
        <div
          className={`mb-5 rounded-xl border px-4 py-3 text-xs font-medium ${
            actionBanner.isError
              ? 'border-red-200 bg-red-50 text-red-800'
              : 'border-teal-200 bg-teal-50 text-teal-900'
          }`}
        >
          {actionBanner.text}
        </div>
      )}

      {!normalizedRouteCode && (
        <div className="rounded-2xl border border-dashed border-slate-300 bg-white p-10 text-center">
          <QrCode className="mx-auto h-10 w-10 text-teal-600" />
          <h2 className="mt-3 text-base font-bold text-navy-900">Ready to Track or Verify a Transfer</h2>
          <p className="mx-auto mt-1 max-w-md text-xs text-slate-500">
            Scan a dispatch QR code using your device camera or type the opaque transfer code above. Only authorized
            donor, receiver, or network administrator accounts can view transfer details.
          </p>
        </div>
      )}

      {normalizedRouteCode && isLoading && (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          Resolving transfer code <span className="font-mono font-semibold text-navy-900">{normalizedRouteCode}</span>...
        </div>
      )}

      {normalizedRouteCode && isError && (
        <div
          data-testid="tracking-error-banner"
          className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-800"
        >
          <div className="flex items-start gap-3">
            <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-red-600" />
            <div>
              <h3 className="font-bold">Unable to Access Transfer {normalizedRouteCode}</h3>
              <p className="mt-1 text-xs">{extractApiErrorMessage(error)}</p>
            </div>
          </div>
        </div>
      )}

      {transfer && (
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
          {/* Left 2 Columns: Summary + Verification Actions */}
          <div className="space-y-6 lg:col-span-2">
            <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
              <div className="flex flex-wrap items-start justify-between gap-3 border-b border-slate-100 pb-4">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-lg font-bold text-navy-900">
                      {transfer.transferNumber}
                    </span>
                    <StatusBadge label={transfer.status} tone={toneForSeverity(transfer.status)} dot />
                    <StatusBadge label={transfer.priority} tone={toneForSeverity(transfer.priority)} />
                  </div>
                  {transfer.qrPayload && (
                    <p className="mt-1 text-xs text-slate-500">
                      Opaque Code:{' '}
                      <span data-testid="tracked-opaque-code" className="font-mono font-semibold text-teal-700">
                        {transfer.qrPayload.trackingCode}
                      </span>
                    </p>
                  )}
                </div>

                {transfer.qrPayload && (
                  <button
                    type="button"
                    onClick={() => setShowQrModal(true)}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-navy-900 hover:bg-slate-50"
                  >
                    <QrCode className="h-3.5 w-3.5" />
                    Show QR Label
                  </button>
                )}
              </div>

              <div className="mt-4 grid grid-cols-1 gap-4 sm:grid-cols-3">
                <div className="rounded-lg bg-slate-50 p-3">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-500">Medicine</p>
                  <p className="mt-1 text-sm font-bold text-navy-900">{transfer.medicineName}</p>
                  <p className="text-xs text-slate-600">
                    {transfer.strength} &bull; {transfer.dosageForm}
                  </p>
                  <p className="mt-0.5 font-mono text-[11px] text-slate-500">{transfer.medicineCode}</p>
                </div>

                <div className="rounded-lg bg-slate-50 p-3">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-500">Donor Hospital</p>
                  <p className="mt-1 text-sm font-bold text-navy-900">{transfer.donorHospitalName}</p>
                  <p className="mt-1 text-xs text-slate-500">
                    Approved by: {transfer.approvedByName ?? 'Pending approval'}
                  </p>
                </div>

                <div className="rounded-lg bg-slate-50 p-3">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-500">
                    Receiver Hospital
                  </p>
                  <p className="mt-1 text-sm font-bold text-navy-900">{transfer.receiverHospitalName}</p>
                  <p className="mt-1 text-xs text-slate-500">
                    Requested by: {transfer.requestedByName}
                  </p>
                </div>
              </div>

              <div className="mt-4">
                <div className="flex items-center justify-between text-xs">
                  <span className="font-semibold text-navy-900">Fulfillment Progress</span>
                  <span className="font-mono text-slate-600">
                    Received {transfer.receivedQty} / {transfer.dispatchedQty ?? transfer.requestedQty}{' '}
                    {transfer.unitOfMeasure} ({progressPct}%)
                  </span>
                </div>
                <div className="mt-1.5 h-2.5 w-full overflow-hidden rounded-full bg-slate-100">
                  <div
                    className="h-full rounded-full bg-teal-600 transition-all"
                    style={{ width: `${progressPct}%` }}
                  />
                </div>
              </div>

              {transfer.allocatedBatches.length > 0 && (
                <div className="mt-4">
                  <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                    FEFO Allocated Batches
                  </h3>
                  <div className="mt-2 grid grid-cols-1 gap-2 sm:grid-cols-2">
                    {transfer.allocatedBatches.map((batch) => (
                      <div
                        key={batch.id}
                        className="flex items-center justify-between rounded-lg border border-slate-200 px-3 py-2 text-xs"
                      >
                        <div>
                          <p className="font-mono font-semibold text-navy-900">{batch.batchNumber}</p>
                          <p className="text-[11px] text-slate-500">Exp: {batch.expiryDate}</p>
                        </div>
                        <div className="text-right font-mono">
                          <p className="font-semibold text-teal-700">
                            {batch.quantityReceived} / {batch.quantityAllocated}
                          </p>
                          <p className="text-[10px] text-slate-500">received / sent</p>
                        </div>
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </div>

            {/* Dispatch Verification Card (Donor, APPROVED) */}
            {canDispatch && (
              <div className="rounded-xl border border-teal-200 bg-teal-50/60 p-5 shadow-sm">
                <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-teal-800">
                  <Truck className="h-4 w-4" />
                  Donor Dispatch Verification
                </div>
                <h3 className="mt-1 text-base font-bold text-navy-900">Verify Opaque Code &amp; Dispatch Stock</h3>
                <p className="mt-1 text-xs text-slate-700">
                  Confirm shipment dispatch of <span className="font-semibold">{transfer.requestedQty}</span>{' '}
                  {transfer.unitOfMeasure} from <span className="font-semibold">{transfer.donorHospitalName}</span>.
                  Donor stock is deducted using FEFO at dispatch with atomic ledger recording.
                </p>
                <button
                  data-testid="verify-dispatch-btn"
                  type="button"
                  onClick={handleVerifyDispatch}
                  disabled={dispatchByCodeMutation.isPending}
                  className="mt-4 inline-flex items-center gap-2 rounded-lg bg-navy-900 px-4 py-2.5 text-xs font-semibold text-white hover:bg-navy-800 disabled:opacity-60"
                >
                  <ShieldCheck className="h-4 w-4 text-teal-400" />
                  {dispatchByCodeMutation.isPending ? 'Verifying Dispatch...' : 'Verify Code & Dispatch FEFO'}
                </button>
              </div>
            )}

            {/* Receipt Verification Card (Receiver, DISPATCHED / PARTIALLY_RECEIVED) */}
            {canReceive && (
              <form
                onSubmit={handleVerifyReceipt}
                className="rounded-xl border border-teal-200 bg-white p-5 shadow-sm"
              >
                <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-teal-700">
                  <PackageCheck className="h-4 w-4" />
                  Receiver Delivery Verification
                </div>
                <h3 className="mt-1 text-base font-bold text-navy-900">Verify &amp; Credit Received Medicine</h3>
                <p className="mt-1 text-xs text-slate-600">
                  Remaining in transit: <span className="font-bold text-navy-900">{transfer.remainingQty}</span>{' '}
                  {transfer.unitOfMeasure}. Enter full or partial quantity physically verified upon arrival.
                </p>

                <div className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <div>
                    <label className="mb-1 block text-xs font-semibold text-navy-900">
                      Quantity Received (max {transfer.remainingQty})
                    </label>
                    <input
                      data-testid="track-receive-qty-input"
                      type="number"
                      required
                      min={1}
                      max={transfer.remainingQty}
                      value={receiveQty}
                      onChange={(e) => setReceiveQty(e.target.value)}
                      className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-navy-900"
                    />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-semibold text-navy-900">
                      Inspection / Seal Notes
                    </label>
                    <input
                      data-testid="track-receive-notes-input"
                      type="text"
                      value={receiveNotes}
                      onChange={(e) => setReceiveNotes(e.target.value)}
                      placeholder="e.g. Cold pack intact, seal verified"
                      className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-navy-900"
                    />
                  </div>
                </div>

                <button
                  data-testid="track-verify-receipt-btn"
                  type="submit"
                  disabled={receiveByCodeMutation.isPending}
                  className="mt-4 inline-flex items-center gap-2 rounded-lg bg-teal-600 px-4 py-2.5 text-xs font-semibold text-white hover:bg-teal-700 disabled:opacity-60"
                >
                  <CheckCircle2 className="h-4 w-4" />
                  {receiveByCodeMutation.isPending ? 'Verifying Receipt...' : 'Verify & Record Receipt'}
                </button>
              </form>
            )}
          </div>

          {/* Right Column: Transfer History Timeline */}
          <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
            <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-teal-700">
              <Clock className="h-4 w-4" />
              Transfer History Timeline
            </div>
            <h2 className="mt-1 text-base font-bold text-navy-900">Verified Audit Trail</h2>

            <ol className="mt-4 space-y-4 border-l-2 border-slate-200 pl-4">
              <li className="relative">
                <span className="absolute -left-[21px] top-1 h-2.5 w-2.5 rounded-full bg-navy-900" />
                <p className="text-xs font-bold text-navy-900">Transfer Requested</p>
                <p className="text-[11px] text-slate-600">
                  {transfer.requestedByName} requested {transfer.requestedQty} {transfer.unitOfMeasure}
                </p>
                {transfer.reason && <p className="text-[11px] text-slate-500">{transfer.reason}</p>}
                <p className="mt-0.5 font-mono text-[10px] text-slate-400">
                  {new Date(transfer.createdAt).toLocaleString()}
                </p>
              </li>

              {transfer.approvedAt && (
                <li className="relative">
                  <span className="absolute -left-[21px] top-1 h-2.5 w-2.5 rounded-full bg-teal-600" />
                  <p className="text-xs font-bold text-navy-900">Approved &amp; Opaque QR Issued</p>
                  <p className="text-[11px] text-slate-600">
                    Approved by {transfer.approvedByName ?? 'Donor Hospital Admin'}
                  </p>
                  {transfer.qrPayload && (
                    <p className="font-mono text-[11px] text-teal-700">{transfer.qrPayload.trackingCode}</p>
                  )}
                  <p className="mt-0.5 font-mono text-[10px] text-slate-400">
                    {new Date(transfer.approvedAt).toLocaleString()}
                  </p>
                </li>
              )}

              {transfer.status === 'REJECTED' && (
                <li className="relative">
                  <span className="absolute -left-[21px] top-1 h-2.5 w-2.5 rounded-full bg-red-600" />
                  <p className="flex items-center gap-1 text-xs font-bold text-red-700">
                    <XCircle className="h-3.5 w-3.5" />
                    Transfer Rejected
                  </p>
                  <p className="text-[11px] text-slate-600">{transfer.rejectionReason ?? 'Rejected by donor'}</p>
                </li>
              )}

              {transfer.status === 'CANCELLED' && (
                <li className="relative">
                  <span className="absolute -left-[21px] top-1 h-2.5 w-2.5 rounded-full bg-slate-500" />
                  <p className="text-xs font-bold text-slate-700">Transfer Cancelled</p>
                  <p className="text-[11px] text-slate-600">
                    By {transfer.cancelledByName ?? 'Authorized user'} &bull;{' '}
                    {transfer.cancellationReason ?? 'Cancelled prior to dispatch'}
                  </p>
                </li>
              )}

              {transfer.dispatchedAt && (
                <li className="relative">
                  <span className="absolute -left-[21px] top-1 h-2.5 w-2.5 rounded-full bg-blue-600" />
                  <p className="text-xs font-bold text-navy-900">Dispatched via FEFO</p>
                  <p className="text-[11px] text-slate-600">
                    Dispatched by {transfer.dispatchedByName ?? 'Donor staff'} ({transfer.dispatchedQty}{' '}
                    {transfer.unitOfMeasure})
                  </p>
                  <p className="mt-0.5 font-mono text-[10px] text-slate-400">
                    {new Date(transfer.dispatchedAt).toLocaleString()}
                  </p>
                </li>
              )}

              {[...transfer.receipts]
                .sort((a, b) => new Date(a.receivedAt).getTime() - new Date(b.receivedAt).getTime())
                .map((receipt, idx, sortedReceipts) => (
                  <li key={receipt.id} className="relative">
                    <span className="absolute -left-[21px] top-1 h-2.5 w-2.5 rounded-full bg-emerald-600" />
                    <p className="flex items-center gap-1 text-xs font-bold text-emerald-800">
                      <FileCheck2 className="h-3.5 w-3.5" />
                      {receipt.verifiedByQr ? 'QR Receipt Verified' : 'Receipt Recorded'}
                      {idx === sortedReceipts.length - 1 && transfer.status === 'RECEIVED' ? ' (Completed)' : ''}
                    </p>
                    <p className="text-[11px] text-slate-600">
                      +{receipt.quantityReceived} {transfer.unitOfMeasure} verified by {receipt.receivedByName}
                    </p>
                    {receipt.notes && <p className="text-[11px] text-slate-500">{receipt.notes}</p>}
                    <p className="mt-0.5 font-mono text-[10px] text-slate-400">
                      {new Date(receipt.receivedAt).toLocaleString()}
                    </p>
                  </li>
                ))}
            </ol>
          </div>
        </div>
      )}

      <QrScannerModal
        open={scannerOpen}
        onClose={() => setScannerOpen(false)}
        onResolvedCode={handleResolvedFromScanner}
      />

      {showQrModal && transfer && (
        <QrPreviewModal transfer={transfer} onClose={() => setShowQrModal(false)} />
      )}
    </div>
  );
}
