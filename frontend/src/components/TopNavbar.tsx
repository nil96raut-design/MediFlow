import { Link } from 'react-router-dom';
import { Bell, Building2, Menu, Server } from 'lucide-react';
import { useBackendHealth } from '../api/health';
import { useDemoAuth } from '../auth/DemoAuthContext';

interface TopNavbarProps {
  onOpenMobileMenu: () => void;
}

export function TopNavbar({ onOpenMobileMenu }: TopNavbarProps) {
  const { user } = useDemoAuth();
  const { data: health, isLoading, isError } = useBackendHealth();

  return (
    <header className="sticky top-0 z-20 flex h-16 items-center justify-between border-b border-slate-200 bg-white/95 px-4 backdrop-blur sm:px-6">
      <div className="flex items-center gap-3">
        <button
          type="button"
          onClick={onOpenMobileMenu}
          className="rounded-lg border border-slate-200 p-2 text-slate-600 hover:bg-slate-50 lg:hidden"
          aria-label="Open navigation"
        >
          <Menu className="h-5 w-5" />
        </button>

        <div className="flex items-center gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3 py-1.5 text-xs font-medium text-navy-800">
          <Building2 className="h-3.5 w-3.5 text-teal-600" />
          <span className="hidden sm:inline">Scope:</span>
          <span className="font-semibold">{user?.hospitalName ?? 'Network'}</span>
        </div>
      </div>

      <div className="flex items-center gap-3">
        <div
          className={`flex items-center gap-2 rounded-full border px-3 py-1 text-xs font-medium ${
            isLoading
              ? 'border-slate-200 bg-slate-50 text-slate-600'
              : isError || health?.status !== 'UP'
                ? 'border-amber-200 bg-amber-50 text-amber-800'
                : 'border-teal-200 bg-teal-50 text-teal-800'
          }`}
          title="Live GET /api/v1/health check via Axios + TanStack Query"
        >
          <Server className="h-3.5 w-3.5" />
          <span className="hidden md:inline">
            {isLoading
              ? 'Checking API...'
              : isError || !health
                ? 'API Offline (Demo Mode)'
                : `API ${health.status} · DB ${health.database}`}
          </span>
          <span className="md:hidden">
            {isLoading ? '...' : isError || !health ? 'Offline' : 'API UP'}
          </span>
        </div>

        <Link
          to="/alerts"
          className="relative rounded-lg border border-slate-200 p-2 text-slate-600 transition hover:bg-slate-50 hover:text-navy-900"
          aria-label="Alerts"
        >
          <Bell className="h-4 w-4" />
          <span className="absolute right-1.5 top-1.5 h-2 w-2 rounded-full bg-red-500" />
        </Link>

        <div className="hidden items-center gap-2.5 border-l border-slate-200 pl-3 sm:flex">
          <div className="flex h-8 w-8 items-center justify-center rounded-full bg-navy-900 text-xs font-bold text-white">
            {user?.fullName
              .split(' ')
              .map((p) => p[0])
              .slice(0, 2)
              .join('')}
          </div>
          <div className="text-left leading-tight">
            <p className="text-xs font-semibold text-navy-900">{user?.fullName}</p>
            <p className="text-[11px] font-medium text-teal-700">{user?.role}</p>
          </div>
        </div>
      </div>
    </header>
  );
}
