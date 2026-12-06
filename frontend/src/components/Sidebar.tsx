import type { LucideIcon } from 'lucide-react';
import { useState } from 'react';
import { NavLink, useNavigate } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  ArrowLeftRight,
  BarChart3,
  Boxes,
  Building2,
  LayoutDashboard,
  LogOut,
  Pill,
  Repeat2,
  ShieldCheck,
  TrendingUp,
  X,
} from 'lucide-react';
import { useDemoAuth } from '../auth/DemoAuthContext';

interface SidebarProps {
  mobileOpen: boolean;
  onCloseMobile: () => void;
}

interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  badge?: string;
  badgeTone?: 'red' | 'teal';
}

const NAV_GROUPS: { section: string; items: NavItem[] }[] = [
  {
    section: 'Operations',
    items: [
      { to: '/dashboard', label: 'Dashboard', icon: LayoutDashboard, badge: 'Live', badgeTone: 'teal' },
      { to: '/inventory', label: 'Inventory', icon: Boxes, badge: 'Live', badgeTone: 'teal' },
      { to: '/forecasting', label: 'Forecasting', icon: TrendingUp, badge: 'Live', badgeTone: 'teal' },
      { to: '/redistribution', label: 'Redistribution', icon: Repeat2, badge: 'Live', badgeTone: 'teal' },
      { to: '/transfers', label: 'Transfers', icon: ArrowLeftRight, badge: 'Live', badgeTone: 'teal' },
    ],
  },
  {
    section: 'Registry & Oversight',
    items: [
      { to: '/hospitals', label: 'Hospitals', icon: Building2, badge: 'Live', badgeTone: 'teal' },
      { to: '/medicines', label: 'Medicines', icon: Pill, badge: 'Live', badgeTone: 'teal' },
      { to: '/alerts', label: 'Alerts', icon: AlertTriangle, badge: 'Live', badgeTone: 'red' },
      { to: '/reports', label: 'Reports', icon: BarChart3, badge: 'Live', badgeTone: 'teal' },
    ],
  },
];

const QUICK_ACCOUNTS = [
  { email: 'coordinator@mediflow.ai', label: 'Network Admin (Catalog)' },
  { email: 'pharmacy@citygeneral.med', label: 'Pharmacist · City General' },
  { email: 'admin@citygeneral.med', label: 'Hospital Admin · City General' },
  { email: 'admin@metrocare.med', label: 'Hospital Admin · Metro Care Hub' },
  { email: 'pharmacy@metrocare.med', label: 'Pharmacist · Metro Care Hub' },
  { email: 'admin@sunrisedistrict.med', label: 'Hospital Admin · Sunrise District' },
  { email: 'pharmacy@sunrisedistrict.med', label: 'Pharmacist · Sunrise District' },
  { email: 'analyst@citygeneral.med', label: 'Analyst · City General' },
];

export function Sidebar({ mobileOpen, onCloseMobile }: SidebarProps) {
  const { user, loginWithCredentials, logout } = useDemoAuth();
  const navigate = useNavigate();
  const [switching, setSwitching] = useState(false);

  const handleLogout = () => {
    logout();
    navigate('/login');
  };

  const handleAccountSwitch = async (email: string) => {
    if (!email || email === user?.email) return;
    const demoPassword = import.meta.env.VITE_DEMO_USER_PASSWORD;
    if (!demoPassword) {
      logout();
      navigate(`/login?email=${encodeURIComponent(email)}`);
      return;
    }
    setSwitching(true);
    try {
      await loginWithCredentials(email, demoPassword);
    } finally {
      setSwitching(false);
    }
  };

  const navContent = (
    <div className="flex h-full flex-col bg-navy-900 text-slate-200">
      <div className="flex h-16 items-center justify-between border-b border-navy-800 px-5">
        <div className="flex items-center gap-2.5">
          <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-teal-600 text-white shadow-sm">
            <Activity className="h-5 w-5" />
          </div>
          <div>
            <div className="text-sm font-bold tracking-wide text-white">MediFlow AI</div>
            <div className="text-[11px] font-medium text-teal-300">Supply &amp; Redistribution</div>
          </div>
        </div>
        <button
          type="button"
          onClick={onCloseMobile}
          className="rounded-md p-1 text-slate-400 hover:bg-navy-800 hover:text-white lg:hidden"
          aria-label="Close navigation"
        >
          <X className="h-5 w-5" />
        </button>
      </div>

      <div className="flex-1 overflow-y-auto px-3 py-4">
        {NAV_GROUPS.map((group) => (
          <div key={group.section} className="mb-6">
            <p className="mb-2 px-3 text-[11px] font-semibold uppercase tracking-wider text-slate-400">
              {group.section}
            </p>
            <nav className="space-y-1">
              {group.items.map((item) => {
                const Icon = item.icon;
                return (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    onClick={onCloseMobile}
                    className={({ isActive }) =>
                      `flex items-center justify-between rounded-lg px-3 py-2.5 text-sm font-medium transition-colors ${
                        isActive
                          ? 'border-l-4 border-teal-400 bg-teal-600/20 text-white'
                          : 'text-slate-300 hover:bg-navy-800 hover:text-white'
                      }`
                    }
                  >
                    <span className="flex items-center gap-3">
                      <Icon className="h-4 w-4 text-teal-400" />
                      {item.label}
                    </span>
                    {item.badge && (
                      <span
                        className={`rounded-full px-2 py-0.5 text-[10px] font-semibold ${
                          item.badgeTone === 'red'
                            ? 'bg-red-500/20 text-red-200'
                            : 'bg-teal-500/20 text-teal-200'
                        }`}
                      >
                        {item.badge}
                      </span>
                    )}
                  </NavLink>
                );
              })}
            </nav>
          </div>
        ))}
      </div>

      <div className="border-t border-navy-800 p-4">
        <div className="mb-2.5 rounded-lg bg-navy-800/80 p-3">
          <div className="flex items-center gap-2 text-xs font-semibold text-teal-300">
            <ShieldCheck className="h-4 w-4" />
            <span>{user?.role ?? 'GUEST'}</span>
          </div>
          <p className="mt-1 truncate text-xs font-medium text-white">{user?.fullName ?? 'Demo User'}</p>
          <p className="truncate text-[11px] text-slate-400">{user?.hospitalName ?? 'All Hospitals'}</p>
          <select
            aria-label="Switch active JWT account"
            disabled={switching}
            value={user?.email ?? ''}
            onChange={(e) => handleAccountSwitch(e.target.value)}
            className="mt-2.5 w-full rounded-md border border-navy-700 bg-navy-900 px-2 py-1.5 text-[11px] text-slate-200 focus:border-teal-500 focus:outline-none"
          >
            {QUICK_ACCOUNTS.map((acc) => (
              <option key={acc.email} value={acc.email}>
                {acc.label}
              </option>
            ))}
          </select>
        </div>
        <button
          type="button"
          onClick={handleLogout}
          className="flex w-full items-center justify-center gap-2 rounded-lg border border-navy-700 bg-navy-800 px-3 py-2 text-xs font-semibold text-slate-200 transition hover:bg-navy-700 hover:text-white"
        >
          <LogOut className="h-3.5 w-3.5" />
          Sign Out
        </button>
      </div>
    </div>
  );

  return (
    <>
      <aside className="hidden lg:fixed lg:inset-y-0 lg:left-0 lg:z-30 lg:block lg:w-64">{navContent}</aside>
      {mobileOpen && (
        <div className="fixed inset-0 z-50 flex lg:hidden">
          <div className="fixed inset-0 bg-navy-950/60" onClick={onCloseMobile} />
          <div className="relative z-10 w-64">{navContent}</div>
        </div>
      )}
    </>
  );
}
