import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Sidebar } from '../components/Sidebar';
import { LoginPage } from '../pages/LoginPage';
import type { DemoUser } from '../types/mediflow';

const mockUseDemoAuth = vi.fn();

vi.mock('../auth/DemoAuthContext', () => ({
  useDemoAuth: () => mockUseDemoAuth(),
}));

function LocationEcho() {
  const loc = useLocation();
  return <div data-testid="current-route">{`${loc.pathname}${loc.search}`}</div>;
}

describe('Login Validation & Role-Based Navigation', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('enforces required login fields, switches quick persona emails, and shows API errors', async () => {
    const user = userEvent.setup();
    const loginWithCredentials = vi.fn().mockRejectedValue({
      response: { data: { error: { message: 'Account disabled or bad credentials' } } },
      isAxiosError: true,
    });

    mockUseDemoAuth.mockReturnValue({
      user: null,
      isAuthenticated: false,
      loginWithCredentials,
      logout: vi.fn(),
    });

    render(
      <MemoryRouter initialEntries={['/login']}>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
        </Routes>
      </MemoryRouter>
    );

    const emailInput = screen.getByLabelText(/email address/i) as HTMLInputElement;
    const passwordInput = screen.getByLabelText(/password/i) as HTMLInputElement;
    expect(emailInput.required).toBe(true);
    expect(passwordInput.required).toBe(true);

    // Click Pharmacist persona preset
    await user.click(screen.getByRole('button', { name: /pharmacist \(city general\)/i }));
    expect(emailInput.value).toBe('pharmacy@citygeneral.med');

    await user.clear(passwordInput);
    await user.type(passwordInput, 'WrongPass#1');
    await user.click(screen.getByRole('button', { name: /enter workspace/i }));

    expect(loginWithCredentials).toHaveBeenCalledWith('pharmacy@citygeneral.med', 'WrongPass#1');
    expect(await screen.findByText(/account disabled or bad credentials/i)).toBeInTheDocument();
  });

  it('renders role identity, navigation links, account switch fallback, and logout navigation', async () => {
    const user = userEvent.setup();
    const logout = vi.fn();
    const hospitalAdmin: DemoUser = {
      id: 2,
      email: 'admin@citygeneral.med',
      fullName: 'Anita Sharma',
      role: 'HOSPITAL_ADMIN',
      hospitalId: 1,
      hospitalName: 'City General Hospital',
    };

    mockUseDemoAuth.mockReturnValue({
      user: hospitalAdmin,
      isAuthenticated: true,
      loginWithCredentials: vi.fn(),
      logout,
    });

    render(
      <MemoryRouter initialEntries={['/dashboard']}>
        <Sidebar mobileOpen={true} onCloseMobile={vi.fn()} />
        <Routes>
          <Route path="/dashboard" element={<LocationEcho />} />
          <Route path="/login" element={<LocationEcho />} />
        </Routes>
      </MemoryRouter>
    );

    expect(screen.getAllByText('HOSPITAL_ADMIN').length).toBeGreaterThan(0);
    expect(screen.getAllByText('City General Hospital').length).toBeGreaterThan(0);

    for (const navLabel of [
      'Dashboard',
      'Inventory',
      'Forecasting',
      'Redistribution',
      'Transfers',
      'Hospitals',
      'Medicines',
      'Alerts',
      'Reports',
    ]) {
      expect(screen.getAllByRole('link', { name: new RegExp(navLabel, 'i') }).length).toBeGreaterThan(0);
    }

    // Account switch without baked env password logs out and redirects to /login?email=...
    const accountSelect = screen.getAllByLabelText(/switch active jwt account/i)[0];
    await user.selectOptions(accountSelect, 'pharmacy@metrocare.med');
    expect(logout).toHaveBeenCalled();
    expect(screen.getByTestId('current-route').textContent).toBe('/login?email=pharmacy%40metrocare.med');
  });
});
