import type { ReactNode } from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { HospitalsPage } from '../pages/HospitalsPage';
import { ReportsPage } from '../pages/ReportsPage';
import type { DemoUser, HospitalOverviewItem, ReportsAnalyticsResponse, StockMovementItem } from '../types/mediflow';

vi.mock('recharts', async (importOriginal) => {
  const actual = await importOriginal<typeof import('recharts')>();
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: ReactNode }) => (
      <div style={{ width: 600, height: 240 }}>{children}</div>
    ),
  };
});

const mockUseDemoAuth = vi.fn();
const mockUseHospitalOverview = vi.fn();
const mockUseScopedHospitals = vi.fn();
const mockUseReportsAnalytics = vi.fn();
const mockUseStockMovements = vi.fn();

vi.mock('../auth/DemoAuthContext', () => ({
  useDemoAuth: () => mockUseDemoAuth(),
}));

vi.mock('../api/auth', () => ({
  useHospitalOverview: () => mockUseHospitalOverview(),
  useScopedHospitals: (enabled?: boolean) => mockUseScopedHospitals(enabled),
}));

vi.mock('../api/analytics', () => ({
  useReportsAnalytics: (hospitalId?: number) => mockUseReportsAnalytics(hospitalId),
}));

vi.mock('../api/ledger', () => ({
  useStockMovements: (params: unknown) => mockUseStockMovements(params),
}));

const HOSPITALS: HospitalOverviewItem[] = [
  {
    id: 1,
    hospitalCode: 'HOSP-DEL-01',
    name: 'City General Hospital',
    city: 'New Delhi',
    state: 'Delhi',
    latitude: 28.6139,
    longitude: 77.209,
    contactPhone: null,
    contactEmail: 'pharmacy@citygeneral.med',
    active: true,
    usableStockUnits: 120,
    criticalCount: 2,
    expiringSoonCount: 0,
    expiredCount: 0,
    activeBatchesCount: 3,
    healthScore: 68,
  },
  {
    id: 2,
    hospitalCode: 'HOSP-DEL-02',
    name: 'Metro Care Hub',
    city: 'Gurugram',
    state: 'Haryana',
    latitude: 28.4595,
    longitude: 77.0266,
    contactPhone: null,
    contactEmail: 'supply@metrocare.med',
    active: true,
    usableStockUnits: 2160,
    criticalCount: 0,
    expiringSoonCount: 1,
    expiredCount: 0,
    activeBatchesCount: 4,
    healthScore: 94,
  },
];

describe('HospitalsPage & ReportsPage Live Integration Views', () => {
  it('HospitalsPage renders network view for NETWORK_ADMIN, supports filtering, and indicates isolation for scoped users', async () => {
    const user = userEvent.setup();
    const netAdmin: DemoUser = {
      id: 1,
      email: 'coordinator@mediflow.ai',
      fullName: 'Arjun Deshmukh',
      role: 'NETWORK_ADMIN',
      hospitalId: null,
      hospitalName: 'Network',
      hospitalCode: 'NET',
    };
    mockUseDemoAuth.mockReturnValue({ user: netAdmin });
    mockUseHospitalOverview.mockReturnValue({
      data: HOSPITALS,
      isLoading: false,
      isError: false,
      error: null,
    });

    const { rerender } = render(<HospitalsPage />);
    expect(screen.getByText(/Network Admin Scope/i)).toBeInTheDocument();
    expect(screen.getByTestId('hospital-card-HOSP-DEL-01')).toBeInTheDocument();
    expect(screen.getByTestId('hospital-card-HOSP-DEL-02')).toBeInTheDocument();

    await user.selectOptions(screen.getByLabelText('Filter by state'), 'Haryana');
    expect(screen.queryByTestId('hospital-card-HOSP-DEL-01')).not.toBeInTheDocument();
    expect(screen.getByTestId('hospital-card-HOSP-DEL-02')).toBeInTheDocument();

    mockUseDemoAuth.mockReturnValue({
      user: {
        id: 2,
        email: 'admin@citygeneral.med',
        fullName: 'Dr. Meera Nair',
        role: 'HOSPITAL_ADMIN',
        hospitalId: 1,
        hospitalName: 'City General Hospital',
        hospitalCode: 'HOSP-DEL-01',
      },
    });
    mockUseHospitalOverview.mockReturnValue({
      data: [HOSPITALS[0]],
      isLoading: false,
      isError: false,
      error: null,
    });

    rerender(<HospitalsPage />);
    expect(screen.getByText(/Hospital Isolation Active/i)).toBeInTheDocument();
  });

  it('ReportsPage renders live transfer analytics KPIs and ledger movements cleanly', async () => {
    const user = userEvent.setup();
    mockUseDemoAuth.mockReturnValue({
      user: {
        id: 1,
        email: 'coordinator@mediflow.ai',
        fullName: 'Arjun Deshmukh',
        role: 'NETWORK_ADMIN',
        hospitalId: null,
        hospitalName: 'Network',
        hospitalCode: 'NET',
      },
    });
    mockUseScopedHospitals.mockReturnValue({
      data: [{ id: 1, hospitalCode: 'HOSP-DEL-01', name: 'City General Hospital', city: 'New Delhi', state: 'Delhi', active: true }],
    });

    const reportsPayload: ReportsAnalyticsResponse = {
      totalTransfersCount: 3,
      completedTransfersCount: 2,
      inTransitTransfersCount: 0,
      totalUnitsDispatched: 523,
      totalUnitsReceived: 523,
      nearExpiryUnitsRescued: 320,
      totalStockMovements: 18,
      movementBreakdown: [
        { movementType: 'OPENING_STOCK', entryCount: 7, netUnits: 2100 },
        { movementType: 'TRANSFER_RECEIPT_IN', entryCount: 3, netUnits: 523 },
      ],
      hospitalTransferSummary: [
        { hospitalId: 2, hospitalName: 'Metro Care Hub', sentUnits: 523, receivedUnits: 0, nearExpiryRescued: 320 },
        { hospitalId: 1, hospitalName: 'City General Hospital', sentUnits: 0, receivedUnits: 523, nearExpiryRescued: 320 },
      ],
    };
    const movements: StockMovementItem[] = [
      {
        id: 101,
        hospitalId: 1,
        hospitalName: 'City General Hospital',
        medicineId: 1,
        medicineCode: 'MED-AMOX-500-CAP',
        medicineName: 'Amoxicillin 500mg',
        batchId: 11,
        batchNumber: 'BATCH-AMX-2590',
        movementType: 'TRANSFER_RECEIPT_IN',
        quantityDelta: 320,
        balanceAfter: 320,
        referenceType: 'TRANSFER',
        referenceId: 5,
        referenceCode: 'TRF-2026-00001',
        performedBy: 3,
        performedByName: 'Anita Verma',
        notes: 'QR verified receipt',
        createdAt: '2026-12-05T10:00:00Z',
      },
    ];

    mockUseReportsAnalytics.mockReturnValue({
      data: reportsPayload,
      isLoading: false,
      isError: false,
      error: null,
    });
    mockUseStockMovements.mockReturnValue({
      data: movements,
      isLoading: false,
      isError: false,
      error: null,
    });

    render(<ReportsPage />);

    expect(screen.getByText('Units Dispatched')).toBeInTheDocument();
    expect(screen.getByText('Units Verified & Received')).toBeInTheDocument();
    expect(screen.getByText('Near-Expiry Units Rescued')).toBeInTheDocument();
    expect(screen.getByText('Live Ledger Movements')).toBeInTheDocument();
    expect(screen.getByText('Amoxicillin 500mg')).toBeInTheDocument();
    expect(screen.getByText('+320')).toBeInTheDocument();

    await user.selectOptions(screen.getByLabelText('Filter ledger by movement type'), 'TRANSFER_RECEIPT_IN');
    expect(mockUseStockMovements).toHaveBeenCalledWith(
      expect.objectContaining({ movementType: 'TRANSFER_RECEIPT_IN' })
    );
  });
});
