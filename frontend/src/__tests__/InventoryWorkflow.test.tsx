import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { InventoryPage } from '../pages/InventoryPage';
import type { DemoUser, InventoryBatchItem, MedicineCatalogItem } from '../types/mediflow';

const mockUseDemoAuth = vi.fn();
const mockUseScopedHospitals = vi.fn();
const mockUseMedicines = vi.fn();
const mockUseInventoryBatches = vi.fn();
const mockUseInventorySummary = vi.fn();
const mockUseDailyConsumptions = vi.fn();
const mockUseStockMovements = vi.fn();
const mockOpeningMutateAsync = vi.fn();

vi.mock('../auth/DemoAuthContext', () => ({
  useDemoAuth: () => mockUseDemoAuth(),
}));

vi.mock('../api/auth', () => ({
  useScopedHospitals: (enabled?: boolean) => mockUseScopedHospitals(enabled),
}));

vi.mock('../api/medicines', () => ({
  useMedicines: (filters?: unknown) => mockUseMedicines(filters),
}));

vi.mock('../api/inventory', () => ({
  useInventoryBatches: (params?: unknown) => mockUseInventoryBatches(params),
  useInventorySummary: (hospitalId?: number) => mockUseInventorySummary(hospitalId),
  useOpeningStock: () => ({ mutateAsync: mockOpeningMutateAsync, isPending: false }),
  usePurchaseReceipt: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useStockAdjustment: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useWriteOffExpired: () => ({ mutateAsync: vi.fn(), isPending: false }),
}));

vi.mock('../api/consumption', () => ({
  useDailyConsumptions: (params?: unknown) => mockUseDailyConsumptions(params),
  useRecordDailyConsumption: () => ({ mutateAsync: vi.fn(), isPending: false }),
}));

vi.mock('../api/ledger', () => ({
  useStockMovements: (params?: unknown) => mockUseStockMovements(params),
}));

const SAMPLE_MEDICINE: MedicineCatalogItem = {
  id: 1,
  medicineCode: 'MED-AMOX-500',
  genericName: 'Amoxicillin',
  brandName: 'Moxikind',
  dosageForm: 'CAPSULE',
  strength: '500mg',
  unitOfMeasure: 'CAPSULES',
  category: 'Antibiotic',
  storageType: 'AMBIENT',
  defaultSafetyStockQty: 50,
  minShelfLifeDays: 15,
  active: true,
};

const SAMPLE_BATCH: InventoryBatchItem = {
  id: 11,
  hospitalId: 1,
  hospitalName: 'City General Hospital',
  medicineId: 1,
  medicineCode: 'MED-AMOX-500',
  medicineName: 'Amoxicillin 500mg',
  brandName: 'Moxikind',
  unitOfMeasure: 'CAPSULES',
  batchNumber: 'BATCH-AMOX-01',
  supplierName: 'MedLine',
  manufacturerName: 'Sun Pharma',
  manufactureDate: '2026-01-10',
  expiryDate: '2026-12-31',
  daysRemaining: 90,
  expiringSoon: false,
  initialQuantity: 200,
  quantityOnHand: 180,
  safetyStockQty: 50,
  unitCost: 12.5,
  status: 'ACTIVE',
  receivedAt: '2026-01-15T10:00:00Z',
};

function setupBaseMocks(role: DemoUser['role'] = 'NETWORK_ADMIN') {
  mockUseDemoAuth.mockReturnValue({
    user: {
      id: 1,
      email: 'user@mediflow.ai',
      fullName: 'Test Operator',
      role,
      hospitalId: role === 'NETWORK_ADMIN' ? null : 1,
      hospitalName: role === 'NETWORK_ADMIN' ? null : 'City General Hospital',
    },
    isAuthenticated: true,
    loginWithCredentials: vi.fn(),
    logout: vi.fn(),
  });
  mockUseScopedHospitals.mockReturnValue({
    data: [
      { id: 1, hospitalCode: 'H1', name: 'City General Hospital', city: 'Delhi', state: 'Delhi', active: true },
      { id: 2, hospitalCode: 'H2', name: 'Metro Care Hub', city: 'Noida', state: 'UP', active: true },
    ],
  });
  mockUseMedicines.mockReturnValue({ data: [SAMPLE_MEDICINE] });
  mockUseInventoryBatches.mockReturnValue({
    data: [SAMPLE_BATCH],
    isLoading: false,
    isError: false,
    error: null,
  });
  mockUseInventorySummary.mockReturnValue({ data: [], isLoading: false });
  mockUseDailyConsumptions.mockReturnValue({ data: [], isLoading: false });
  mockUseStockMovements.mockReturnValue({ data: [], isLoading: false });
}

describe('InventoryPage Workflows, Filtering, Batch Validation & Permissions', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('filters inventory batches by hospital, medicine, status, expiring flag and query', async () => {
    const user = userEvent.setup();
    setupBaseMocks('NETWORK_ADMIN');

    render(
      <MemoryRouter>
        <InventoryPage />
      </MemoryRouter>
    );

    expect(screen.getByText('BATCH-AMOX-01')).toBeInTheDocument();

    await user.selectOptions(screen.getByDisplayValue('All Hospitals'), '2');
    await user.selectOptions(screen.getByDisplayValue('All Statuses'), 'EXPIRED');
    await user.click(screen.getByLabelText(/expiring ≤ 45 days/i));
    await user.type(screen.getByPlaceholderText(/search batch #/i), 'AMOX');

    await waitFor(() => {
      expect(mockUseInventoryBatches).toHaveBeenLastCalledWith({
        hospitalId: 2,
        medicineId: undefined,
        status: 'EXPIRED',
        expiringWithinDays: 45,
        q: 'AMOX',
      });
    });
  });

  it('displays batch validation requirements and surfaces backend date validation errors', async () => {
    const user = userEvent.setup();
    setupBaseMocks('PHARMACIST');
    mockOpeningMutateAsync.mockRejectedValueOnce({
      response: { data: { error: { message: 'Expiry date must be strictly after manufacture date.' } } },
      isAxiosError: true,
    });

    render(
      <MemoryRouter>
        <InventoryPage />
      </MemoryRouter>
    );

    await user.click(screen.getByRole('button', { name: /opening stock/i }));

    const batchInput = screen.getByPlaceholderText('BATCH-2026-001') as HTMLInputElement;
    const mfgInput = screen.getByPlaceholderText('Sun Pharma') as HTMLInputElement;
    expect(batchInput.required).toBe(true);
    expect(mfgInput.required).toBe(true);

    await user.type(batchInput, 'BATCH-BAD-01');
    await user.type(screen.getByPlaceholderText('MedLine Distributors'), 'Apex Pharma');
    await user.type(mfgInput, 'Cipla');
    await user.click(screen.getByRole('button', { name: /submit & record ledger/i }));

    expect(await screen.findByText(/expiry date must be strictly after manufacture date/i)).toBeInTheDocument();
  });

  it('prevents unauthorized actions for ANALYST and renders loading and empty states', () => {
    setupBaseMocks('ANALYST');
    mockUseInventoryBatches.mockReturnValue({
      data: [],
      isLoading: true,
      isError: false,
      error: null,
    });

    const { rerender } = render(
      <MemoryRouter>
        <InventoryPage />
      </MemoryRouter>
    );

    expect(screen.getByText(/read-only for analyst/i)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /opening stock/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /record consumption/i })).not.toBeInTheDocument();
    expect(screen.getByText(/loading batch inventory/i)).toBeInTheDocument();

    mockUseInventoryBatches.mockReturnValue({
      data: [],
      isLoading: false,
      isError: false,
      error: null,
    });
    rerender(
      <MemoryRouter>
        <InventoryPage />
      </MemoryRouter>
    );
    expect(screen.getByText(/no inventory batches found for the current filters/i)).toBeInTheDocument();
  });
});
