import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { PackageCheck } from 'lucide-react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { KpiCard } from '../components/KpiCard';
import { StatusBadge, toneForSeverity } from '../components/StatusBadge';
import { LoginPage } from '../pages/LoginPage';

const mockLoginWithCredentials = vi.fn();

vi.mock('../auth/DemoAuthContext', () => ({
  useDemoAuth: () => ({
    loginWithCredentials: mockLoginWithCredentials,
  }),
}));

describe('Auth LoginPage & Shared UI Components', () => {
  it('LoginPage initializes with empty password when no env override is baked and authenticates on submit', async () => {
    const user = userEvent.setup();
    mockLoginWithCredentials.mockResolvedValueOnce(undefined);

    render(
      <MemoryRouter>
        <LoginPage />
      </MemoryRouter>
    );

    const emailInput = screen.getByLabelText(/Email Address/i) as HTMLInputElement;
    const passwordInput = screen.getByLabelText(/Password/i) as HTMLInputElement;

    expect(passwordInput.value).toBe('');

    await user.click(screen.getByRole('button', { name: /Pharmacist \(City General\)/i }));
    expect(emailInput.value).toBe('pharmacy@citygeneral.med');

    await user.type(passwordInput, 'RuntimeTestPass#2026');
    await user.click(screen.getByRole('button', { name: /Enter Workspace/i }));

    expect(mockLoginWithCredentials).toHaveBeenCalledWith(
      'pharmacy@citygeneral.med',
      'RuntimeTestPass#2026'
    );
  });

  it('LoginPage displays API error alert when authentication fails', async () => {
    const user = userEvent.setup();
    mockLoginWithCredentials.mockRejectedValueOnce(new Error('Invalid email or password'));

    render(
      <MemoryRouter>
        <LoginPage />
      </MemoryRouter>
    );

    await user.type(screen.getByLabelText(/Password/i), 'WrongPass');
    await user.click(screen.getByRole('button', { name: /Enter Workspace/i }));

    expect(await screen.findByText(/Invalid email or password/i)).toBeInTheDocument();
  });

  it('StatusBadge & KpiCard map severity tones and display KPI metrics cleanly', () => {
    expect(toneForSeverity('CRITICAL')).toBe('red');
    expect(toneForSeverity('SUGGESTED')).toBe('navy');
    expect(toneForSeverity('PARTIALLY_RECEIVED')).toBe('amber');
    expect(toneForSeverity('DISPATCHED')).toBe('teal');
    expect(toneForSeverity('RECEIVED')).toBe('teal');

    render(
      <div>
        <StatusBadge label="RECEIVED" tone={toneForSeverity('RECEIVED')} dot />
        <KpiCard
          title="Active Batches"
          value={12}
          subtitle="Non-expired stock lots"
          icon={PackageCheck}
          tone="teal"
        />
      </div>
    );

    expect(screen.getByText('RECEIVED')).toBeInTheDocument();
    expect(screen.getByText('Active Batches')).toBeInTheDocument();
    expect(screen.getByText('12')).toBeInTheDocument();
  });
});
