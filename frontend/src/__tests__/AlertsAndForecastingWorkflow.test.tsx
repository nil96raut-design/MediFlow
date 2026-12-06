import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AlertsPage } from '../pages/AlertsPage';
import { ForecastingPage } from '../pages/ForecastingPage';
import type { DemoUser, LiveAlertItem, LiveForecastItem } from '../types/mediflow';

const mockUseDemoAuth = vi.fn();
const mockUseScopedHospitals = vi.fn();
const mockUseAlerts = vi.fn();
const mockAckMutateAsync = vi.fn();
const mockEvalMutateAsync = vi.fn();
const mockUseForecasts = vi.fn();
const mockUseForecastTrend = vi.fn();
const mockRecalcMutateAsync = vi.fn();

vi.mock('recharts', async () => {
  const actual = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: React.ReactNode }) => (
      <div style={{ width: 640, height: 280 }}>{children}</div>
    ),
  };
});

vi.mock('../auth/DemoAuthContext', () => ({
  useDemoAuth: () => mockUseDemoAuth(),
}));

vi.mock('../api/auth', () => ({
  useScopedHospitals: (enabled?: boolean) => mockUseScopedHospitals(enabled),
}));

vi.mock('../api/alerts', () => ({
  useAlerts: (params?: unknown) => mockUseAlerts(params),
  useAcknowledgeAlert: () => ({ mutateAsync: mockAckMutateAsync, isPending: false }),
  useEvaluateAlerts: () => ({ mutateAsync: mockEvalMutateAsync, isPending: false }),
}));

vi.mock('../api/forecasting', () => ({
  useForecasts: (params?: unknown) => mockUseForecasts(params),
  useForecastTrendAndEvaluation: (params?: unknown) => mockUseForecastTrend(params),
  useRecalculateForecasts: () => ({ mutateAsync: mockRecalcMutateAsync, isPending: false }),
}));

const SAMPLE_ALERTS: LiveAlertItem[] = [
  {
    id: 1,
    hospitalId: 1,
    hospitalName: 'City General Hospital',
    medicineId: 10,
    medicineCode: 'MED-INS',
    medicineName: 'Insulin Glargine',
    batchId: 100,
    batchNumber: 'B-EXP-1',
    alertType: 'EXPIRING_SOON',
    severity: 'HIGH',
    status: 'OPEN',
    title: 'Batch Expiring in 12 Days — B-EXP-1',
    message: '30 VIALS expire on 2026-06-27.',
    calculatedEstimate: false,
    createdAt: '2026-06-15T10:00:00Z',
    updatedAt: '2026-06-15T10:00:00Z',
    acknowledgedAt: null,
    resolvedAt: null,
  },
  {
    id: 2,
    hospitalId: 1,
    hospitalName: 'City General Hospital',
    medicineId: 11,
    medicineCode: 'MED-AMOX',
    medicineName: 'Amoxicillin 500mg',
    batchId: null,
    batchNumber: null,
    alertType: 'STOCKOUT_RISK',
    severity: 'CRITICAL',
    status: 'OPEN',
    title: 'Estimated Stockout Risk (1.8d Cover) — Amoxicillin',
    message: 'Usable stock leaves <2d cover.',
    calculatedEstimate: true,
    createdAt: '2026-06-15T10:00:00Z',
    updatedAt: '2026-06-15T10:00:00Z',
    acknowledgedAt: null,
    resolvedAt: null,
  },
];

const UNAVAILABLE_FORECAST: LiveForecastItem = {
  id: 91,
  hospitalId: 2,
  hospitalName: 'Metro Care Hub',
  medicineId: 10,
  medicineCode: 'MED-NEW',
  medicineName: 'New Drug 50mg',
  unitOfMeasure: 'VIALS',
  category: 'Critical Care',
  forecastDate: '2026-06-15',
  avgLast7d: 0,
  avgLast28d: 0,
  avgDailyDemand: 0,
  predicted7dDemand: 0,
  predicted14dDemand: 0,
  currentUsableStock: 40,
  safetyStockQty: 20,
  reorderPointQty: 20,
  predictedShortageQty: 0,
  daysOfCover: null,
  confidenceLevel: 'UNAVAILABLE',
  historyDaysCount: 0,
  confidenceReason: 'No consumption records in trailing 28-day lookback window; forecast marked unavailable.',
  riskLevel: 'NO_DEMAND',
  modelVersion: 'WMA_7_28_V1',
  calculatedAt: '2026-06-15T10:00:00Z',
};

function setupUser(role: DemoUser['role']) {
  mockUseDemoAuth.mockReturnValue({
    user: {
      id: 1,
      email: 'ops@mediflow.ai',
      fullName: 'Operator',
      role,
      hospitalId: 1,
      hospitalName: 'City General Hospital',
    },
    isAuthenticated: true,
    loginWithCredentials: vi.fn(),
    logout: vi.fn(),
  });
  mockUseScopedHospitals.mockReturnValue({ data: [] });
}

describe('Alerts & Forecasting Workflows', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders low-stock, expiry, and estimate alerts, runs dedup scan, acknowledges alert, and handles API errors', async () => {
    const user = userEvent.setup();
    setupUser('PHARMACIST');
    mockUseAlerts.mockReturnValue({
      data: SAMPLE_ALERTS,
      isLoading: false,
      isError: false,
      error: null,
    });
    mockEvalMutateAsync.mockResolvedValueOnce({
      createdCount: 0,
      updatedCount: 2,
      resolvedCount: 1,
      activeOpenCount: 2,
    });

    render(
      <MemoryRouter>
        <AlertsPage />
      </MemoryRouter>
    );

    expect(screen.getByText(/Batch Expiring in 12 Days/i)).toBeInTheDocument();
    expect(screen.getByText(/Estimated Stockout Risk/i)).toBeInTheDocument();
    expect(screen.getByText('Actual Inventory Record')).toBeInTheDocument();
    expect(screen.getByText('Calculated Estimate')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /run alert scan now/i }));
    expect(await screen.findByText(/0 created, 2 refreshed \(0 duplicates\), 1 auto-resolved/i)).toBeInTheDocument();

    const ackButtons = screen.getAllByRole('button', { name: /acknowledge/i });
    await user.click(ackButtons[0]);
    expect(mockAckMutateAsync).toHaveBeenCalledWith(1);
  });

  it('displays API error state on AlertsPage and hides scan control for ANALYST', () => {
    setupUser('ANALYST');
    mockUseAlerts.mockReturnValue({
      data: [],
      isLoading: false,
      isError: true,
      error: new Error('Alert engine unreachable'),
    });

    render(
      <MemoryRouter>
        <AlertsPage />
      </MemoryRouter>
    );

    expect(screen.getByText(/alert engine unreachable/i)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /run alert scan now/i })).not.toBeInTheDocument();
  });

  it('renders forecast chart trajectories, UNAVAILABLE forecast warning, and blocks ANALYST recalculation', async () => {
    const user = userEvent.setup();
    setupUser('PHARMACIST');
    mockUseForecasts.mockReturnValue({
      data: [UNAVAILABLE_FORECAST],
      isLoading: false,
      isError: false,
      error: null,
    });
    mockUseForecastTrend.mockReturnValue({
      isLoading: false,
      data: {
        forecast: UNAVAILABLE_FORECAST,
        series: [
          {
            date: '2026-06-14',
            label: 'Jun 14',
            kind: 'HISTORY',
            historicalConsumption: 0,
            predictedConsumption: 0,
            availableStock: 40,
            reorderThreshold: 20,
          },
          {
            date: '2026-06-15',
            label: 'Jun 15',
            kind: 'FORECAST',
            historicalConsumption: null,
            predictedConsumption: 5.5,
            availableStock: 35,
            reorderThreshold: 20,
          },
        ],
        evaluation: {
          hospitalId: 2,
          hospitalName: 'Metro Care Hub',
          medicineId: 10,
          medicineCode: 'MED-NEW',
          medicineName: 'New Drug 50mg',
          modelVersion: 'WMA_7_28_V1',
          status: 'INSUFFICIENT_HISTORY',
          holdoutDaysRequested: 7,
          evaluatedPointsCount: 0,
          mapeEvaluatedPointsCount: 0,
          mae: null,
          mape: null,
          note: 'Insufficient consumption history for held-out evaluation.',
          points: [],
        },
      },
    });
    mockRecalcMutateAsync.mockResolvedValueOnce({
      forecastDate: '2026-06-15',
      modelVersion: 'WMA_7_28_V1',
      pairsEvaluated: 1,
      unavailableCount: 1,
      lowConfidenceCount: 0,
      shortageCount: 0,
    });

    const { rerender } = render(
      <MemoryRouter>
        <ForecastingPage />
      </MemoryRouter>
    );

    expect(screen.getByText(/forecast unavailable:/i)).toBeInTheDocument();
    expect(screen.getByText(/no consumption records in trailing 28-day lookback window/i)).toBeInTheDocument();
    expect(screen.getByText('Unavailable')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /recalculate forecasts/i }));
    await waitFor(() => expect(mockRecalcMutateAsync).toHaveBeenCalled());

    setupUser('ANALYST');
    rerender(
      <MemoryRouter>
        <ForecastingPage />
      </MemoryRouter>
    );
    expect(screen.queryByRole('button', { name: /recalculate forecasts/i })).not.toBeInTheDocument();
  });
});
