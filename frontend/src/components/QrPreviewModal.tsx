import { QRCodeSVG } from 'qrcode.react';
import { ArrowUpRight, Check, Copy, Link2, QrCode, ShieldCheck, X } from 'lucide-react';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import type { LiveTransferItem } from '../types/mediflow';

interface QrPreviewModalProps {
  transfer: LiveTransferItem | null;
  onClose: () => void;
}

export function QrPreviewModal({ transfer, onClose }: QrPreviewModalProps) {
  const navigate = useNavigate();
  const [copiedField, setCopiedField] = useState<'code' | 'url' | null>(null);

  if (!transfer || !transfer.qrPayload) return null;

  const { trackingCode, trackingPath } = transfer.qrPayload;
  // Security requirement: encode ONLY the opaque tracking URL inside the QR code.
  // Sensitive inventory fields (medicines, quantities, batches, hospitals) must NEVER appear inside the QR payload.
  const trackingUrl = `${window.location.origin}${trackingPath}`;

  const handleCopy = async (field: 'code' | 'url', value: string) => {
    await navigator.clipboard?.writeText(value);
    setCopiedField(field);
    setTimeout(() => setCopiedField(null), 2000);
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
      <div className="w-full max-w-lg rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
        <div className="flex items-start justify-between">
          <div>
            <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-teal-700">
              <QrCode className="h-4 w-4" />
              Opaque Transfer Tracking QR
            </div>
            <h2 className="mt-1 text-lg font-bold text-navy-900">{transfer.transferNumber}</h2>
            <p className="text-xs text-slate-500">
              {transfer.donorHospitalName} &rarr; {transfer.receiverHospitalName}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close QR modal"
            className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="my-5 flex flex-col items-center rounded-xl border border-slate-200 bg-slate-50 p-5">
          <div className="rounded-xl bg-white p-3 shadow-sm">
            <QRCodeSVG value={trackingUrl} size={184} fgColor="#0B1F3A" level="M" />
          </div>

          <div className="mt-3 rounded-lg border border-teal-200 bg-teal-50 px-3 py-1.5 text-center">
            <p className="text-[10px] font-semibold uppercase tracking-wider text-teal-700">
              Opaque Transfer Code
            </p>
            <p
              data-testid="qr-tracking-code"
              className="font-mono text-base font-bold tracking-wide text-navy-900"
            >
              {trackingCode}
            </p>
          </div>

          <p className="mt-2.5 text-center text-xs text-slate-600">
            Resolves exclusively to the hospital-isolated tracking screen. No batch, medicine, or
            quantity metadata is embedded in this QR code.
          </p>
        </div>

        <div className="rounded-lg border border-slate-200 bg-slate-900 p-3 text-[11px] text-teal-300">
          <div className="flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-wider text-slate-400">
            <ShieldCheck className="h-3.5 w-3.5 text-teal-400" />
            QR Encoded URL Only
          </div>
          <p data-testid="qr-encoded-url" className="mt-1 break-all font-mono">
            {trackingUrl}
          </p>
        </div>

        <div className="mt-4 flex flex-wrap justify-end gap-2">
          <button
            type="button"
            onClick={() => handleCopy('code', trackingCode)}
            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs font-semibold text-navy-900 hover:bg-slate-50"
          >
            {copiedField === 'code' ? (
              <Check className="h-3.5 w-3.5 text-teal-600" />
            ) : (
              <Copy className="h-3.5 w-3.5" />
            )}
            {copiedField === 'code' ? 'Copied Code' : 'Copy Code'}
          </button>
          <button
            type="button"
            onClick={() => handleCopy('url', trackingUrl)}
            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs font-semibold text-navy-900 hover:bg-slate-50"
          >
            {copiedField === 'url' ? (
              <Check className="h-3.5 w-3.5 text-teal-600" />
            ) : (
              <Link2 className="h-3.5 w-3.5" />
            )}
            {copiedField === 'url' ? 'Copied URL' : 'Copy URL'}
          </button>
          <button
            type="button"
            onClick={() => {
              onClose();
              navigate(trackingPath);
            }}
            className="inline-flex items-center gap-1.5 rounded-lg bg-teal-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-teal-700"
          >
            Open Tracking Screen
            <ArrowUpRight className="h-3.5 w-3.5" />
          </button>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg bg-navy-900 px-4 py-2 text-xs font-semibold text-white hover:bg-navy-800"
          >
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
