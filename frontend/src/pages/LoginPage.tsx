import React, { useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { Activity, AlertCircle, ArrowRight, Lock, Mail, ShieldCheck } from 'lucide-react';
import { extractApiErrorMessage } from '../api/client';
import { useDemoAuth } from '../auth/DemoAuthContext';

const SEEDED_PERSONAS = [
  {
    email: 'coordinator@mediflow.ai',
    label: 'Network Admin',
    desc: 'All hospitals · Medicine Catalog CRUD',
  },
  {
    email: 'pharmacy@citygeneral.med',
    label: 'Pharmacist (City General)',
    desc: 'HOSP-DEL-01 · Opening, PO, Consumption, Adj',
  },
  {
    email: 'pharmacy@metrocare.med',
    label: 'Pharmacist (Metro Care)',
    desc: 'HOSP-DEL-02 · Hospital-isolated stock',
  },
  {
    email: 'admin@citygeneral.med',
    label: 'Hospital Admin (City General)',
    desc: 'HOSP-DEL-01 · Inventory & Approvals',
  },
];

export function LoginPage() {
  const { loginWithCredentials } = useDemoAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const redirectTarget =
    (location.state as { from?: string } | null)?.from &&
    (location.state as { from?: string }).from !== '/login'
      ? (location.state as { from: string }).from
      : '/dashboard';
  const queryEmail = new URLSearchParams(location.search).get('email');
  const [email, setEmail] = useState(queryEmail || 'coordinator@mediflow.ai');
  const [password, setPassword] = useState(import.meta.env.VITE_DEMO_USER_PASSWORD ?? '');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await loginWithCredentials(email, password);
      navigate(redirectTarget, { replace: true });
    } catch (err) {
      setError(extractApiErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="flex min-h-screen bg-slate-50">
      <div className="hidden flex-col justify-between bg-navy-900 p-10 text-white lg:flex lg:w-1/2">
        <div className="flex items-center gap-3">
          <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-teal-600">
            <Activity className="h-6 w-6 text-white" />
          </div>
          <div>
            <span className="text-lg font-bold tracking-tight">MediFlow AI</span>
            <p className="text-xs text-teal-300">Problem Statement P5 · Healthcare Supply Chain</p>
          </div>
        </div>

        <div className="max-w-lg">
          <span className="inline-flex items-center gap-1.5 rounded-full border border-teal-500/30 bg-teal-500/10 px-3 py-1 text-xs font-semibold text-teal-300">
            <ShieldCheck className="h-3.5 w-3.5" />
            Real-Time Drug Inventory &amp; Redistribution
          </span>
          <h1 className="mt-5 text-4xl font-bold leading-tight">
            Prevent drug stockouts and rescue near-expiry hospital stock.
          </h1>
          <p className="mt-4 text-sm leading-relaxed text-slate-300">
            FEFO batch tracking, deterministic demand forecasting, safety-stock-preserving redistribution
            recommendations, and HMAC-SHA256 QR-verified hospital transfers—backed by an immutable ledger.
          </p>

          <div className="mt-8 grid grid-cols-3 gap-4 border-t border-navy-800 pt-6">
            <div>
              <p className="text-2xl font-bold text-teal-400">0%</p>
              <p className="text-xs text-slate-400">Negative Stock Allowed</p>
            </div>
            <div>
              <p className="text-2xl font-bold text-teal-400">FEFO</p>
              <p className="text-xs text-slate-400">Non-Expired Dispatch Only</p>
            </div>
            <div>
              <p className="text-2xl font-bold text-teal-400">QR + HMAC</p>
              <p className="text-xs text-slate-400">Single-Use Receipt Proof</p>
            </div>
          </div>
        </div>

        <p className="text-xs text-slate-400">MediFlow AI Modular Monolith · Java 21 / Spring Boot 3.5 / React</p>
      </div>

      <div className="flex flex-1 items-center justify-center p-6 sm:p-10">
        <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-8 shadow-sm">
          <div className="mb-6">
            <div className="mb-3 flex items-center gap-2 lg:hidden">
              <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-teal-600 text-white">
                <Activity className="h-4 w-4" />
              </div>
              <span className="text-base font-bold text-navy-900">MediFlow AI</span>
            </div>
            <h2 className="text-2xl font-bold text-navy-900">Sign in to MediFlow AI</h2>
            <p className="mt-1 text-xs text-slate-500">
              Authenticates against Spring Security JWT (<code className="text-teal-700">/api/v1/auth/login</code>).
            </p>
          </div>

          <div className="mb-5">
            <label className="mb-2 block text-xs font-semibold uppercase tracking-wider text-slate-500">
              Seeded RBAC Accounts
            </label>
            <div className="grid grid-cols-2 gap-2">
              {SEEDED_PERSONAS.map((opt) => (
                <button
                  key={opt.email}
                  type="button"
                  onClick={() => setEmail(opt.email)}
                  className={`rounded-xl border p-2.5 text-left transition ${
                    email === opt.email
                      ? 'border-teal-600 bg-teal-50/70 ring-1 ring-teal-600'
                      : 'border-slate-200 bg-white hover:border-slate-300 hover:bg-slate-50'
                  }`}
                >
                  <p className="text-xs font-bold text-navy-900">{opt.label}</p>
                  <p className="mt-0.5 text-[11px] leading-snug text-slate-500">{opt.desc}</p>
                </button>
              ))}
            </div>
          </div>

          <form onSubmit={handleSubmit} className="space-y-4">
            <div>
              <label htmlFor="login-email" className="mb-1.5 block text-xs font-semibold text-navy-900">
                Email Address
              </label>
              <div className="relative">
                <Mail className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                <input
                  id="login-email"
                  type="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  className="w-full rounded-lg border border-slate-300 py-2 pl-9 pr-3 text-sm text-navy-900 focus:border-teal-600 focus:outline-none focus:ring-1 focus:ring-teal-600"
                  required
                />
              </div>
            </div>

            <div>
              <label htmlFor="login-password" className="mb-1.5 block text-xs font-semibold text-navy-900">
                Password
              </label>
              <div className="relative">
                <Lock className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                <input
                  id="login-password"
                  type="password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder="Enter demo password (from DEMO_USER_PASSWORD)"
                  className="w-full rounded-lg border border-slate-300 py-2 pl-9 pr-3 text-sm text-navy-900 focus:border-teal-600 focus:outline-none focus:ring-1 focus:ring-teal-600"
                  required
                />
              </div>
            </div>

            {error && (
              <div className="flex items-start gap-2 rounded-lg border border-red-200 bg-red-50 p-3 text-xs text-red-700">
                <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                <span>{error}</span>
              </div>
            )}

            <button
              type="submit"
              disabled={submitting}
              className="flex w-full items-center justify-center gap-2 rounded-lg bg-navy-900 px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-navy-800 disabled:opacity-60"
            >
              {submitting ? 'Authenticating...' : 'Enter Workspace'}
              <ArrowRight className="h-4 w-4" />
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
