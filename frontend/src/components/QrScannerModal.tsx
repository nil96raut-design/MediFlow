import jsQR from 'jsqr';
import { Camera, CameraOff, Keyboard, QrCode, RefreshCw, X } from 'lucide-react';
import { useCallback, useEffect, useRef, useState } from 'react';

export function extractTransferTrackingCode(rawValue: string): string {
  const trimmed = rawValue.trim();
  if (!trimmed) return '';

  // Handle full URLs or relative paths such as .../transfers/track/MFT-ABCD-EFGH-JKLM
  const trackMatch = trimmed.match(/\/transfers\/track\/([^/?#]+)/i);
  if (trackMatch && trackMatch[1]) {
    return decodeURIComponent(trackMatch[1]).trim().toUpperCase();
  }

  // Fallback for legacy JSON QR payload if pasted manually
  if (trimmed.startsWith('{')) {
    try {
      const parsed = JSON.parse(trimmed) as { trackingCode?: string; transferNumber?: string };
      if (parsed.trackingCode) return parsed.trackingCode.trim().toUpperCase();
      if (parsed.transferNumber) return parsed.transferNumber.trim().toUpperCase();
    } catch {
      // fall through
    }
  }

  return trimmed.toUpperCase();
}

interface QrScannerModalProps {
  open: boolean;
  onClose: () => void;
  onResolvedCode: (code: string) => void;
  title?: string;
}

export function QrScannerModal({
  open,
  onClose,
  onResolvedCode,
  title = 'Scan Transfer QR or Enter Code',
}: QrScannerModalProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const rafRef = useRef<number | null>(null);

  const [cameraState, setCameraState] = useState<'starting' | 'active' | 'unavailable'>('starting');
  const [cameraError, setCameraError] = useState<string | null>(null);
  const [manualInput, setManualInput] = useState('');
  const [manualError, setManualError] = useState<string | null>(null);

  const stopCamera = useCallback(() => {
    if (rafRef.current !== null) {
      cancelAnimationFrame(rafRef.current);
      rafRef.current = null;
    }
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((track) => track.stop());
      streamRef.current = null;
    }
    if (videoRef.current) {
      videoRef.current.srcObject = null;
    }
  }, []);

  const handleDecodedValue = useCallback(
    (rawValue: string) => {
      const extracted = extractTransferTrackingCode(rawValue);
      if (!extracted) return;
      stopCamera();
      onResolvedCode(extracted);
      onClose();
    },
    [onClose, onResolvedCode, stopCamera]
  );

  const startCamera = useCallback(async () => {
    stopCamera();
    setCameraState('starting');
    setCameraError(null);

    if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
      setCameraState('unavailable');
      setCameraError('Browser camera capture is unavailable in this environment. Use manual transfer code entry below.');
      return;
    }

    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: 'environment' } },
        audio: false,
      });
      streamRef.current = stream;

      if (videoRef.current) {
        videoRef.current.srcObject = stream;
        await videoRef.current.play();
      }
      setCameraState('active');

      const nativeDetectorCtor = (
        window as unknown as {
          BarcodeDetector?: new (opts?: { formats?: string[] }) => {
            detect: (source: HTMLVideoElement | HTMLCanvasElement) => Promise<Array<{ rawValue?: string }>>;
          };
        }
      ).BarcodeDetector;

      const detector = nativeDetectorCtor ? new nativeDetectorCtor({ formats: ['qr_code'] }) : null;

      const scanFrame = async () => {
        const video = videoRef.current;
        const canvas = canvasRef.current;
        if (!video || video.readyState < 2 || !streamRef.current) {
          rafRef.current = requestAnimationFrame(() => {
            void scanFrame();
          });
          return;
        }

        try {
          if (detector) {
            const barcodes = await detector.detect(video);
            const raw = barcodes.find((b) => b.rawValue)?.rawValue;
            if (raw) {
              handleDecodedValue(raw);
              return;
            }
          }

          if (canvas && video.videoWidth > 0 && video.videoHeight > 0) {
            canvas.width = video.videoWidth;
            canvas.height = video.videoHeight;
            const ctx = canvas.getContext('2d', { willReadFrequently: true });
            if (ctx) {
              ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
              const imageData = ctx.getImageData(0, 0, canvas.width, canvas.height);
              const decoded = jsQR(imageData.data, imageData.width, imageData.height, {
                inversionAttempts: 'attemptBoth',
              });
              if (decoded?.data) {
                handleDecodedValue(decoded.data);
                return;
              }
            }
          }
        } catch {
          // Continue frame scan
        }

        rafRef.current = requestAnimationFrame(() => {
          void scanFrame();
        });
      };

      rafRef.current = requestAnimationFrame(() => {
        void scanFrame();
      });
    } catch (err) {
      setCameraState('unavailable');
      const msg =
        err instanceof Error && err.message
          ? `Camera unavailable (${err.message}). Enter the transfer code manually below.`
          : 'Camera permission denied or no camera device detected. Enter the transfer code manually below.';
      setCameraError(msg);
    }
  }, [handleDecodedValue, stopCamera]);

  useEffect(() => {
    if (!open) {
      stopCamera();
      return;
    }
    setManualError(null);
    void startCamera();
    return () => {
      stopCamera();
    };
  }, [open, startCamera, stopCamera]);

  if (!open) return null;

  const submitManual = (e: React.FormEvent) => {
    e.preventDefault();
    const extracted = extractTransferTrackingCode(manualInput);
    if (!extracted) {
      setManualError('Enter an opaque transfer code (e.g. MFT-XXXX-XXXX-XXXX) or paste the tracking URL.');
      return;
    }
    setManualError(null);
    stopCamera();
    onResolvedCode(extracted);
    onClose();
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/60 p-4">
      <div className="w-full max-w-lg rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
        <div className="flex items-start justify-between">
          <div>
            <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-teal-700">
              <QrCode className="h-4 w-4" />
              QR Camera Scanner &amp; Manual Fallback
            </div>
            <h2 className="mt-1 text-lg font-bold text-navy-900">{title}</h2>
          </div>
          <button
            type="button"
            onClick={() => {
              stopCamera();
              onClose();
            }}
            aria-label="Close scanner modal"
            className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="mt-4 overflow-hidden rounded-xl border border-slate-200 bg-slate-950">
          {cameraState === 'unavailable' ? (
            <div className="flex flex-col items-center justify-center px-6 py-8 text-center">
              <CameraOff className="h-8 w-8 text-amber-400" />
              <p className="mt-2 text-xs font-medium text-slate-200">{cameraError}</p>
              <button
                type="button"
                onClick={() => void startCamera()}
                className="mt-3 inline-flex items-center gap-1.5 rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-semibold text-slate-200 hover:bg-slate-800"
              >
                <RefreshCw className="h-3.5 w-3.5" />
                Retry Camera
              </button>
            </div>
          ) : (
            <div className="relative aspect-video w-full bg-slate-950">
              <video
                ref={videoRef}
                muted
                playsInline
                className="h-full w-full object-cover"
              />
              <canvas ref={canvasRef} className="hidden" />
              <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
                <div className="h-40 w-40 rounded-2xl border-2 border-teal-400/90 shadow-[0_0_0_9999px_rgba(11,31,58,0.45)]" />
              </div>
              <div className="absolute bottom-2 left-3 inline-flex items-center gap-1.5 rounded-full bg-navy-950/80 px-3 py-1 text-[11px] font-medium text-teal-300">
                <Camera className="h-3.5 w-3.5" />
                {cameraState === 'starting' ? 'Initializing camera...' : 'Point camera at MediFlow Transfer QR'}
              </div>
            </div>
          )}
        </div>

        <form onSubmit={submitManual} className="mt-4 space-y-2.5">
          <label className="flex items-center gap-1.5 text-xs font-semibold text-navy-900">
            <Keyboard className="h-3.5 w-3.5 text-teal-600" />
            Manual Transfer Code / URL Fallback
          </label>
          <div className="flex gap-2">
            <input
              data-testid="manual-tracking-code-input"
              type="text"
              value={manualInput}
              onChange={(e) => {
                setManualInput(e.target.value);
                setManualError(null);
              }}
              placeholder="e.g. MFT-7X9K-2P4Q-8M3R or /transfers/track/MFT-..."
              className="flex-1 rounded-lg border border-slate-200 px-3 py-2 font-mono text-xs text-navy-900 focus:border-teal-500 focus:outline-none"
            />
            <button
              data-testid="manual-tracking-code-submit"
              type="submit"
              className="rounded-lg bg-teal-600 px-4 py-2 text-xs font-semibold text-white hover:bg-teal-700"
            >
              Resolve
            </button>
          </div>
          {manualError && <p className="text-xs font-medium text-red-600">{manualError}</p>}
        </form>
      </div>
    </div>
  );
}
