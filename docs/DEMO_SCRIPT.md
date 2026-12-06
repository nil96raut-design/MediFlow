# MediFlow AI — Live Hackathon Demo Script

**Recommended Presentation Duration:** 5–6 minutes  
**Pre-seeded Dataset:** 3 Hospitals (`City General Hospital`, `Metro Care Hub`, `Sunrise District Hospital`), 5 Canonical Medicines, **105 days** of historical consumption, `WMA_7_28_V1` forecasts with `MAE`/`MAPE` validation, automated shortage/expiry alerts, a completed baseline transfer (`MFT-DEMO-7K9P-4X2R`), and a live actionable transfer (`TRF-2026-00002`).

> Set `DEMO_USER_PASSWORD` in `.env` before starting the backend (optionally set `VITE_DEMO_USER_PASSWORD` in untracked `frontend/.env.local` if you want one-click role switching in the sidebar during your pitch).

---

## Act 1 — Executive Network Overview (0:00 – 1:00)

1. Open `http://localhost:3000` (Docker) or `http://localhost:5173` (local dev).
2. Sign in as **Network Coordinator** (`coordinator@mediflow.ai`).
3. Show the **Dashboard** (`/dashboard`):
   - Highlight total hospitals (`3`), total available stock, open alerts (`LOW_STOCK`, `EXPIRING_SOON`, `EXPIRED_BATCH`, `CRITICAL_INVENTORY`), and clear separation between **Actual Recorded Inventory** and **Calculated Demand Estimates**.
4. Open **Hospitals** (`/hospitals`):
   - Show live facility health across the 3 nodes:
     - `City General Hospital` (`HOSP-DEL-01`) in critical shortage (`Amoxicillin 42`, `Insulin 18`).
     - `Metro Care Hub` (`HOSP-DEL-02`) holding healthy buffer + bulk Amoxicillin surplus (including near-expiry lot `BATCH-AMX-2590`, expiring in ~34 days).
     - `Sunrise District Hospital` (`HOSP-DEL-03`) holding cold-chain Insulin surplus + expired Epinephrine batch locked from transfer.

---

## Act 2 — 105-Day Demand Forecasting & Held-Out Validation (1:00 – 2:00)

1. Navigate to **Forecasting** (`/forecasting`).
2. Select `City General Hospital — MED-AMOX-500-CAP (HIGH)`:
   - Show the **105-day historical demand trend** plotted alongside the deterministic `WMA_7_28_V1` projection (`0.7 × last 7d + 0.3 × last 28d`), projected stock trajectory, and reorder threshold (`317` units).
   - Point to the **Held-Out Walk-Forward Backtest** panel displaying leak-free `MAE` and `MAPE` accuracy across the evaluation window.
3. Point to `Sunrise District — Epinephrine` in the forecast matrix to highlight honesty guardrails: sparse 1-day history is clearly marked `LOW` confidence rather than overconfident predictions.

---

## Act 3 — Smart Redistribution & Safety-Stock Protection (2:00 – 3:00)

1. Navigate to **Redistribution** (`/redistribution`) and click **Generate Recommendations**.
2. Inspect the top match: **Metro Care Hub → City General Hospital (Amoxicillin 500mg)**:
   - Explain why the engine recommends this exact quantity: donor safety stock and protected demand (`MAX(safetyStock, dailyDemand × (leadTime + safetyDays))`) remain untouched, FEFO prioritizes the batch expiring in 34 days (`Near-Expiry Rescue`), and inventory balances are **not altered** while generating recommendations.
3. Click **Convert to Transfer** to submit a `REQUESTED` transfer order (`TRF-...`).

---

## Act 4 — Approval, Non-Sensitive Opaque QR & Hospital Isolation (3:00 – 4:15)

1. Switch persona to **Hospital Admin · Metro Care Hub** (`admin@metrocare.med`) — the **donor** approver.
2. Open **Transfers** (`/transfers`) and click **Approve** on the newly created `TRF-...` row:
   - Point out that donor inventory is STILL `0` changed until dispatch, and an **opaque tracking code (`MFT-XXXX-XXXX-XXXX`)** is issued immediately.
3. Click **QR** on that row:
   - Show judges the **QR Encoded URL Only**: `http://.../transfers/track/MFT-XXXX-XXXX-XXXX` — zero drug names, quantities, batch numbers, or secrets appear inside the QR payload.
4. *(Security Showcase)* Briefly verify isolation as **Hospital Admin · Sunrise District** (`admin@sunrisedistrict.med`) navigating to `/transfers/track/MFT-...`: the API enforces `403 HOSPITAL_ACCESS_DENIED` because Sunrise District is neither donor nor receiver.

---

## Act 5 — Dispatch Verification, Camera QR / Code Receipt & Immutable Ledger (4:15 – 5:30)

1. Switch to **Pharmacist · Metro Care Hub** (`pharmacy@metrocare.med`), open the tracking screen (`/transfers/track/MFT-...`), and click **Verify Code & Dispatch FEFO**:
   - Donor stock deducts atomically in FEFO order (`BATCH-AMX-2590` depleted first, remainder from `BATCH-AMX-2612`) and writes immutable `TRANSFER_DISPATCH_OUT` ledger records.
2. Switch to **Pharmacist · City General Hospital** (`pharmacy@citygeneral.med`). On `/transfers`, click **Scan QR / Enter Code**:
   - Show live browser camera scanner UI (`getUserMedia` + `jsQR`) and demonstrate the **Manual Transfer Code / URL Fallback**.
   - On `/transfers/track/MFT-...`, first record a **partial receipt** (`50%` of shipment) → status moves to `PARTIALLY_RECEIVED`. Then submit the remaining carton → status completes to `RECEIVED`.
   - Highlight the chronological **Verified Audit Trail** on the right.
3. Finish as `coordinator@mediflow.ai` on **Reports** (`/reports`): show updated **Units Dispatched**, **Units Verified & Received**, **Near-Expiry Units Rescued**, and the immutable `stock_movements` audit ledger (`TRANSFER_DISPATCH_OUT` and `TRANSFER_RECEIPT_IN` rows balancing every batch to zero discrepancy).
