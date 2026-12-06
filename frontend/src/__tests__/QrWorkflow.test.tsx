import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { QrPreviewModal } from '../components/QrPreviewModal';
import { extractTransferTrackingCode, QrScannerModal } from '../components/QrScannerModal';
import { TransferTrackingPage } from '../pages/TransferTrackingPage';
import type { DemoUser, LiveTransferItem } from '../types/mediflow';

const mockUseDemoAuth = vi.fn();
const mockUseTrackTransfer = vi.fn();
const mockDispatchMutateAsync = vi.fn();
const mockReceiveMutateAsync = vi.fn();

vi.mock('../auth/DemoAuthContext', () => ({
  useDemoAuth: () => mockUseDemoAuth(),
}));

vi.mock('../api/transfers', () => ({
  useTrackTransfer: (code?: string) => mockUseTrackTransfer(code),
  useDispatchByCode: () => ({ mutateAsync: mockDispatchMutateAsync, isPending: false }),
  useReceiveByCode: () => ({ mutateAsync: mockReceiveMutateAsync, isPending: false }),
}));

function buildSampleTransfer(overrides: Partial<LiveTransferItem> = {}): LiveTransferItem {
  return {
    id: 42,
    transferNumber: 'TRF-2026-00042',
    recommendationId: null,
    donorHospitalId: 2,
    donorHospitalName: 'Metro Care Hub',
    receiverHospitalId: 1,
    receiverHospitalName: 'City General Hospital',
    medicineId: 1,
    medicineCode: 'MED-AMOX-500-CAP',
    medicineName: 'Amoxicillin 500mg',
    dosageForm: 'CAPSULE',
    strength: '500mg',
    unitOfMeasure: 'CAPSULES',
    requestedQty: 120,
    dispatchedQty: null,
    receivedQty: 0,
    remainingQty: 0,
    status: 'APPROVED',
    priority: 'HIGH',
    reason: 'Critical ward restock',
    rejectionReason: null,
    cancellationReason: null,
    receiptNotes: null,
    requestedByName: 'Anita Verma',
    approvedByName: 'Vikram Sethi',
    dispatchedByName: null,
    receivedByName: null,
    cancelledByName: null,
    approvedAt: '2026-12-05T09:00:00Z',
    dispatchedAt: null,
    receivedAt: null,
    cancelledAt: null,
    qrVerifiedAt: null,
    qrPayload: {
      trackingCode: 'MFT-8Y6R-J8T9-UJQD',
      trackingPath: '/transfers/track/MFT-8Y6R-J8T9-UJQD',
      transferNumber: 'TRF-2026-00042',
      qrToken: 'MFT-8Y6R-J8T9-UJQD',
      signature: null,
    },
    allocatedBatches: [],
    receipts: [],
    createdAt: '2026-12-05T08:00:00Z',
    ...overrides,
  };
}

describe('QR Workflow & Transfer Tracking Components', () => {
  it('extractTransferTrackingCode normalizes codes, full tracking URLs, and legacy payloads', () => {
    expect(extractTransferTrackingCode('mft-8y6r-j8t9-ujqd')).toBe('MFT-8Y6R-J8T9-UJQD');
    expect(
      extractTransferTrackingCode('https://mediflow.local/transfers/track/MFT-8Y6R-J8T9-UJQD?ref=scan')
    ).toBe('MFT-8Y6R-J8T9-UJQD');
    expect(extractTransferTrackingCode('{"trackingCode":"mft-demo-7k9p-4x2r"}')).toBe(
      'MFT-DEMO-7K9P-4X2R'
    );
  });

  it('QrPreviewModal encodes ONLY the opaque tracking URL with zero sensitive inventory metadata', () => {
    const transfer = buildSampleTransfer();
    render(
      <MemoryRouter>
        <QrPreviewModal transfer={transfer} onClose={vi.fn()} />
      </MemoryRouter>
    );

    const codeText = screen.getByTestId('qr-tracking-code').textContent?.trim();
    const encodedUrl = screen.getByTestId('qr-encoded-url').textContent?.trim();

    expect(codeText).toBe('MFT-8Y6R-J8T9-UJQD');
    expect(encodedUrl).toBe(`${window.location.origin}/transfers/track/MFT-8Y6R-J8T9-UJQD`);
    expect(encodedUrl).not.toContain('Amoxicillin');
    expect(encodedUrl).not.toContain('120');
    expect(encodedUrl).not.toContain('Metro Care');
    expect(encodedUrl).not.toContain('TRF-2026-00042');
    expect(document.querySelector('svg')).toBeInTheDocument();
  });

  it('QrScannerModal falls back cleanly when browser camera is unavailable and validates manual input', async () => {
    const user = userEvent.setup();
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: {
        getUserMedia: vi.fn().mockRejectedValue(new Error('Permission denied')),
      },
    });

    const onResolvedCode = vi.fn();
    const onClose = vi.fn();
    render(<QrScannerModal open onClose={onClose} onResolvedCode={onResolvedCode} />);

    expect(await screen.findByText(/Camera unavailable/i)).toBeInTheDocument();

    await user.click(screen.getByTestId('manual-tracking-code-submit'));
    expect(screen.getByText(/Enter an opaque transfer code/i)).toBeInTheDocument();
    expect(onResolvedCode).not.toHaveBeenCalled();

    await user.type(
      screen.getByTestId('manual-tracking-code-input'),
      'http://localhost:5173/transfers/track/mft-8y6r-j8t9-ujqd'
    );
    await user.click(screen.getByTestId('manual-tracking-code-submit'));

    expect(onResolvedCode).toHaveBeenCalledWith('MFT-8Y6R-J8T9-UJQD');
    expect(onClose).toHaveBeenCalled();
  });

  it('TransferTrackingPage exposes Dispatch button strictly to donor operator in APPROVED state and sorts timeline chronologically', () => {
    const donorPharm: DemoUser = {
      id: 5,
      email: 'pharmacy@metrocare.med',
      fullName: 'Rohan Kulkarni',
      role: 'PHARMACIST',
      hospitalId: 2,
      hospitalName: 'Metro Care Hub',
      hospitalCode: 'HOSP-DEL-02',
    };
    mockUseDemoAuth.mockReturnValue({ user: donorPharm });

    mockUseTrackTransfer.mockReturnValue({
      data: buildSampleTransfer({
        status: 'APPROVED',
      }),
      isLoading: false,
      isError: false,
      error: null,
      refetch: vi.fn(),
    });

    const { rerender } = render(
      <MemoryRouter initialEntries={['/transfers/track/MFT-8Y6R-J8T9-UJQD']}>
        <Routes>
          <Route path="/transfers/track/:code" element={<TransferTrackingPage />} />
        </Routes>
      </MemoryRouter>
    );

    expect(screen.getByTestId('verify-dispatch-btn')).toBeInTheDocument();
    expect(screen.queryByTestId('track-verify-receipt-btn')).not.toBeInTheDocument();

    // Switch to Receiver Pharmacist with unsorted receipts -> must sort chronologically and mark newest Completed
    const receiverPharm: DemoUser = {
      id: 3,
      email: 'pharmacy@citygeneral.med',
      fullName: 'Anita Verma',
      role: 'PHARMACIST',
      hospitalId: 1,
      hospitalName: 'City General Hospital',
      hospitalCode: 'HOSP-DEL-01',
    };
    mockUseDemoAuth.mockReturnValue({ user: receiverPharm });
    mockUseTrackTransfer.mockReturnValue({
      data: buildSampleTransfer({
        status: 'RECEIVED',
        dispatchedQty: 120,
        receivedQty: 120,
        remainingQty: 0,
        dispatchedAt: '2026-12-05T09:10:00Z',
        dispatchedByName: 'Rohan Kulkarni',
        receipts: [
          {
            id: 20,
            quantityReceived: 70,
            verifiedByQr: true,
            receivedBy: 3,
            receivedByName: 'Anita Verma',
            notes: 'Second final carton',
            receivedAt: '2026-12-05T10:30:00Z',
          },
          {
            id: 19,
            quantityReceived: 50,
            verifiedByQr: true,
            receivedBy: 3,
            receivedByName: 'Anita Verma',
            notes: 'First partial carton',
            receivedAt: '2026-12-05T10:00:00Z',
          },
        ],
      }),
      isLoading: false,
      isError: false,
      error: null,
      refetch: vi.fn(),
    });

    rerender(
      <MemoryRouter initialEntries={['/transfers/track/MFT-8Y6R-J8T9-UJQD']}>
        <Routes>
          <Route path="/transfers/track/:code" element={<TransferTrackingPage />} />
        </Routes>
      </MemoryRouter>
    );

    const timelineItems = screen.getAllByRole('listitem');
    const joinedText = timelineItems.map((el) => el.textContent).join(' | ');
    expect(joinedText.indexOf('First partial carton')).toBeLessThan(
      joinedText.indexOf('Second final carton')
    );
    expect(screen.getByText(/QR Receipt Verified \(Completed\)/i)).toBeInTheDocument();
  });

  it('TransferTrackingPage renders isolation error alert cleanly when unauthorized', () => {
    mockUseDemoAuth.mockReturnValue({
      user: {
        id: 8,
        email: 'admin@sunrisedistrict.med',
        fullName: 'Dr. Rajesh Verma',
        role: 'HOSPITAL_ADMIN',
        hospitalId: 3,
        hospitalName: 'Sunrise District Hospital',
        hospitalCode: 'HOSP-DEL-03',
      },
    });

    mockUseTrackTransfer.mockReturnValue({
      data: undefined,
      isLoading: false,
      isError: true,
      error: new Error('Forbidden'),
      refetch: vi.fn(),
    });

    render(
      <MemoryRouter initialEntries={['/transfers/track/MFT-8Y6R-J8T9-UJQD']}>
        <Routes>
          <Route path="/transfers/track/:code" element={<TransferTrackingPage />} />
        </Routes>
      </MemoryRouter>
    );

    expect(screen.getByTestId('tracking-error-banner')).toHaveTextContent(
      /Unable to Access Transfer MFT-8Y6R-J8T9-UJQD/i
    );
  });
});
