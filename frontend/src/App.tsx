import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AppLayout } from './components/AppLayout';
import { DemoAuthProvider } from './auth/DemoAuthContext';
import { AlertsPage } from './pages/AlertsPage';
import { DashboardPage } from './pages/DashboardPage';
import { ForecastingPage } from './pages/ForecastingPage';
import { HospitalsPage } from './pages/HospitalsPage';
import { InventoryPage } from './pages/InventoryPage';
import { LoginPage } from './pages/LoginPage';
import { MedicinesPage } from './pages/MedicinesPage';
import { RedistributionPage } from './pages/RedistributionPage';
import { ReportsPage } from './pages/ReportsPage';
import { TransferTrackingPage } from './pages/TransferTrackingPage';
import { TransfersPage } from './pages/TransfersPage';

export function App() {
  return (
    <DemoAuthProvider>
      <BrowserRouter>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route element={<AppLayout />}>
            <Route path="/dashboard" element={<DashboardPage />} />
            <Route path="/hospitals" element={<HospitalsPage />} />
            <Route path="/medicines" element={<MedicinesPage />} />
            <Route path="/inventory" element={<InventoryPage />} />
            <Route path="/forecasting" element={<ForecastingPage />} />
            <Route path="/redistribution" element={<RedistributionPage />} />
            <Route path="/transfers" element={<TransfersPage />} />
            <Route path="/transfers/track" element={<TransferTrackingPage />} />
            <Route path="/transfers/track/:code" element={<TransferTrackingPage />} />
            <Route path="/alerts" element={<AlertsPage />} />
            <Route path="/reports" element={<ReportsPage />} />
          </Route>
          <Route path="*" element={<Navigate to="/dashboard" replace />} />
        </Routes>
      </BrowserRouter>
    </DemoAuthProvider>
  );
}

export default App;
