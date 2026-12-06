import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { RedistributionPage } from '../pages/RedistributionPage';
import { TransfersPage } from '../pages/TransfersPage';
import type { DemoUser, LiveRecommendationItem, LiveTransferItem } from '../types/mediflow';

const mockUseDemoAuth = vi.fn();
const mockUseRecommendations = vi.fn();
const mockGenerateMutate = vi.fn();
const mockDismissMutate = vi.fn();
const mockCreateTransferMutate = vi.fn();
const mockUseTransfers = vi.fn();
const mockApproveMutate = vi.fn();
const mockDispatchMutate = vi.fn();
const mockReceiveMutate = vi.fn();
const mockVerifyQrMutate = vi.fn();

vi.mock('../auth/DemoAuthContext', () => ({
  useDemoAuth: () => mockUseDemoAuth(),
}));

vi.mock('../api/auth', () => ({
  useHospitalDirectory: () => ({ data: [] }),
}));

vi.mock('../api/medicines', () => ({
  useMedicines: () => ({ data: [] }),
}));

vi.mock('../api/redistribution', () => ({
  useRecommendations: (status?: unknown) => mockUseRecommendations(status),
  useGenerateRecommendations: () => ({ mutateAsync: mockGenerateMutate, isPending: false }),
  useDismissRecommendation: () => ({ mutateAsync: mockDismissMutate, isPending: false }),
}));

vi.mock('../api/transfers', () => ({
  useTransfers: (filters?: unknown) => mockUseTransfers(filters),
  useCreateTransfer: () => ({ mutateAsync: mockCreateTransferMutate, isPending: false }),
  useApproveTransfer: () => ({ mutateAsync: mockApproveMutate, isPending: false }),
  useRejectTransfer: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useCancelTransfer: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useDispatchTransfer: () => ({ mutateAsync: mockDispatchMutate, isPending: false }),
  useReceiveTransfer: () => ({ mutateAsync: mockReceiveMutate, isPending: false }),
  useVerifyQrTransfer: () => ({ mutateAsync: mockVerifyQrMutate, isPending: false }),
}));

const SAMPLE_REC: LiveRecommendationItem = {
  id: 7,
  donorHospitalId: 1,
  donorHospitalName: 'City General Hospital',
  receiverHospitalId: 2,
  receiverHospitalName: 'Metro Care Hub',
  medicineId: 10,
  medicineCode: 'MED-AMOX-500',
  medicineName: 'Amoxicillin 500mg',
  dosageForm: 'CAPSULE',
  strength: '500mg',
  unitOfMeasure: 'CAPSULES',
  recommendedQty: 60,
  donorUsableStock: 300,
  donorSafetyStock: 50,
  donorProtectedStock: 120,
  donorSurplus: 180,
  eligibleBatchQty: 250,
  receiverUsableStock: 10,
  destinationTargetStock: 100,
  destinationDeficit: 90,
  receiverDaysOfCover: 1.5,
  distanceKm: 14.2,
  priorityScore: 88.5,
  nearExpiryRescue: true,
  fefoBatchSummary: 'B-FEFO-01 (60 units, 35d left)',
  reasonSummary: 'Metro Care Hub needs Amoxicillin 500mg with 1.5d cover.',
  status: 'SUGGESTED',
  generatedAt: '2026-06-15T10:00:00Z',
  expiresAt: '2026-06-17T10:00:00Z',
};

function baseTransfer(overrides: Partial<LiveTransferItem> = {}): LiveTransferItem {
  return {
    id: 55,
    transferNumber: 'TRF-2026-00055',
    recommendationId: null,
    donorHospitalId: 1,
    donorHospitalName: 'City General Hospital',
    receiverHospitalId: 2,
    receiverHospitalName: 'Metro Care Hub',
    medicineId: 10,
    medicineCode: 'MED-AMOX-500',
    medicineName: 'Amoxicillin 500mg',
    dosageForm: 'CAPSULE',
    strength: '500mg',
    unitOfMeasure: 'CAPSULES',
    requestedQty: 60,
    dispatchedQty: null,
    receivedQty: 0,
    remainingQty: 0,
    status: 'REQUESTED',
    priority: 'HIGH',
    reason: 'Shortage transfer',
    rejectionReason: null,
    cancellationReason: null,
    receiptNotes: null,
    requestedByName: 'Metro Pharm',
    approvedByName: null,
    dispatchedByName: null,
    receivedByName: null,
    cancelledByName: null,
    approvedAt: null,
    dispatchedAt: null,
    receivedAt: null,
    cancelledAt: null,
    qrVerifiedAt: null,
    qrPayload: {
      trackingCode: 'MFT-ABCD-1234-EFGH',
      trackingPath: '/transfers/track/MFT-ABCD-1234-EFGH',
      transferNumber: 'TRF-2026-00055',
      qrToken: 'MFT-ABCD-1234-EFGH',
      signature: 'sig-hmac-valid',
    },
    allocatedBatches: [],
    receipts: [],
    createdAt: '2026-06-15T09:00:00Z',
    ...overrides,
  };
}

function mockUser(role: DemoUser['role'], hospitalId: number | null) {
  mockUseDemoAuth.mockReturnValue({
    user: {
      id: 2,
      email: 'actor@mediflow.ai',
      fullName: 'Actor',
      role,
      hospitalId,
      hospitalName: hospitalId === 1 ? 'City General Hospital' : 'Metro Care Hub',
    },
    isAuthenticated: true,
    loginWithCredentials: vi.fn(),
    logout: vi.fn(),
  });
}

describe('Redistribution & Transfer Lifecycle UI Workflows', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders redistribution recommendation details, reserve metrics, conversion, and empty/error states', async () => {
    const user = userEvent.setup();
    mockUser('HOSPITAL_ADMIN', 1);
    mockUseRecommendations.mockReturnValue({
      data: [SAMPLE_REC],
      isLoading: false,
      isError: false,
      error: null,
    });
    mockCreateTransferMutate.mockResolvedValueOnce({
      transferNumber: 'TRF-2026-00999',
      requestedQty: 60,
    });

    const { rerender } = render(
      <MemoryRouter>
        <RedistributionPage />
      </MemoryRouter>
    );

    expect(screen.getByText('Score 88.5 / 100')).toBeInTheDocument();
    expect(screen.getByText('500mg · CAPSULE')).toBeInTheDocument();
    expect(screen.getByText(/14\.2 km proximity/i)).toBeInTheDocument();
    expect(screen.getByText(/240 \/ 120 protected/i)).toBeInTheDocument();
    expect(screen.getByText(/B-FEFO-01/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /convert to transfer/i }));
    expect(await screen.findByText(/created transfer request trf-2026-00999/i)).toBeInTheDocument();

    mockUseRecommendations.mockReturnValue({
      data: [],
      isLoading: false,
      isError: true,
      error: new Error('Redistribution engine timeout'),
    });
    rerender(
      <MemoryRouter>
        <RedistributionPage />
      </MemoryRouter>
    );
    expect(screen.getByText(/redistribution engine timeout/i)).toBeInTheDocument();
    expect(screen.getByText(/no recommendations match this status filter/i)).toBeInTheDocument();
  });

  it('supports donor approval, dispatch confirmation, partial receipt modal, QR failures and success', async () => {
    const user = userEvent.setup();

    // 1. Donor Hospital Admin approves REQUESTED transfer and dispatches APPROVED transfer
    mockUser('HOSPITAL_ADMIN', 1);
    mockUseTransfers.mockReturnValue({
      data: [
        baseTransfer({ id: 55, status: 'REQUESTED' }),
        baseTransfer({ id: 56, transferNumber: 'TRF-2026-00056', status: 'APPROVED' }),
      ],
      isLoading: false,
      isError: false,
      error: null,
    });
    mockApproveMutate.mockResolvedValueOnce(baseTransfer({ id: 55, status: 'APPROVED' }));
    mockDispatchMutate.mockResolvedValueOnce(
      baseTransfer({
        id: 56,
        transferNumber: 'TRF-2026-00056',
        status: 'DISPATCHED',
        dispatchedQty: 60,
        allocatedBatches: [
          {
            id: 1,
            donorBatchId: 10,
            receiverBatchId: null,
            batchNumber: 'B-1',
            expiryDate: '2026-10-01',
            quantityAllocated: 60,
            quantityReceived: 0,
            remainingToReceive: 60,
          },
        ],
      })
    );

    const { rerender } = render(
      <MemoryRouter>
        <TransfersPage />
      </MemoryRouter>
    );

    await user.click(screen.getByRole('button', { name: /^approve$/i }));
    expect(await screen.findByText(/trf-2026-00055 approved/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /dispatch fefo/i }));
    expect(await screen.findByText(/trf-2026-00056 dispatched \(60 units/i)).toBeInTheDocument();

    // 2. Receiver Pharmacist cannot see Approve button, handles partial receipt and QR failure/success
    mockUser('PHARMACIST', 2);
    mockUseTransfers.mockReturnValue({
      data: [
        baseTransfer({
          id: 56,
          transferNumber: 'TRF-2026-00056',
          status: 'DISPATCHED',
          dispatchedQty: 60,
          receivedQty: 0,
          remainingQty: 60,
        }),
      ],
      isLoading: false,
      isError: false,
      error: null,
    });
    mockReceiveMutate.mockResolvedValueOnce(
      baseTransfer({
        id: 56,
        transferNumber: 'TRF-2026-00056',
        status: 'PARTIALLY_RECEIVED',
        dispatchedQty: 60,
        receivedQty: 25,
        remainingQty: 35,
      })
    );

    rerender(
      <MemoryRouter>
        <TransfersPage />
      </MemoryRouter>
    );

    expect(screen.queryByRole('button', { name: /^approve$/i })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /^receive$/i }));

    const qtyInput = screen.getByDisplayValue('60') as HTMLInputElement;
    await user.clear(qtyInput);
    await user.type(qtyInput, '25');
    await user.click(screen.getByRole('button', { name: /confirm & credit stock/i }));

    expect(
      await screen.findByText(/trf-2026-00056 → partially_received: cumulative received 25 \/ 60/i)
    ).toBeInTheDocument();

    // Empty QR submit triggers client validation error
    await user.click(screen.getByTestId('panel-verify-receipt-btn'));
    expect(await screen.findByText(/scan a transfer qr or enter an opaque transfer code/i)).toBeInTheDocument();

    // Unknown QR reference shows API error
    mockVerifyQrMutate.mockRejectedValueOnce({
      response: { data: { error: { message: 'No transfer found matching tracking code: MFT-BAD-0000' } } },
      isAxiosError: true,
    });
    await user.type(screen.getByTestId('panel-verify-code-input'), 'MFT-BAD-0000');
    await user.click(screen.getByTestId('panel-verify-receipt-btn'));
    expect(await screen.findByText(/no transfer found matching tracking code: mft-bad-0000/i)).toBeInTheDocument();

    // Valid QR reference shows receipt verification success
    mockVerifyQrMutate.mockResolvedValueOnce(
      baseTransfer({
        id: 56,
        transferNumber: 'TRF-2026-00056',
        status: 'RECEIVED',
        dispatchedQty: 60,
        receivedQty: 60,
        remainingQty: 0,
      })
    );
    await user.clear(screen.getByTestId('panel-verify-code-input'));
    await user.type(screen.getByTestId('panel-verify-code-input'), 'MFT-ABCD-1234-EFGH');
    await user.click(screen.getByTestId('panel-verify-receipt-btn'));
    expect(await screen.findByText(/receipt verified \(trf-2026-00056\): 60\/60 received/i)).toBeInTheDocument();
  });
});
