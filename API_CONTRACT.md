# MediFlow AI — REST API Contract (`/api/v1`)

> **Backend**: Spring Boot 3.5.x REST API (JSON over HTTP)  
> **Authentication**: Stateless Bearer JWT (`Authorization: Bearer <token>`)  
> **Companion Docs**: [ARCHITECTURE.md](./ARCHITECTURE.md) | [DATABASE_SCHEMA.md](./DATABASE_SCHEMA.md) | [PRODUCT_REQUIREMENTS.md](./PRODUCT_REQUIREMENTS.md)

---

## 1. API Conventions & Envelopes

- **Base Path**: `/api/v1` (except `/actuator/health`)
- **Validation**: All request DTOs validated via `jakarta.validation` (`@NotNull`, `@NotBlank`, `@Positive`, `@Min`, `@Future`).
- **Hospital Isolation**: Hospital-scoped endpoints derive `hospitalId` strictly from the verified JWT `MediFlowPrincipal`. Client-supplied `hospitalId` query filters are honored only for `NETWORK_ADMIN`.

### Standard Success Envelope
```json
{
  "data": { ... },
  "requestId": "req-8a7c1f20",
  "timestamp": "2026-12-04T15:30:00.000Z"
}
```

### Standard Error Envelope
```json
{
  "error": {
    "code": "SAFETY_STOCK_VIOLATION",
    "message": "Transfer quantity would reduce donor hospital stock below safety stock (50 units).",
    "details": [
      { "field": "requestedQty", "issue": "Maximum transferable surplus is 120 units" }
    ],
    "requestId": "req-8a7c1f20",
    "timestamp": "2026-12-04T15:30:00.000Z"
  }
}
```

### Business & Security Error Codes

| HTTP | `error.code` | Condition |
| :--- | :--- | :--- |
| `400` | `VALIDATION_ERROR` | DTO field validation failed |
| `401` | `UNAUTHORIZED` | Missing, expired, or invalid JWT |
| `403` | `HOSPITAL_ACCESS_DENIED` | Role forbidden or cross-hospital access attempt |
| `404` | `RESOURCE_NOT_FOUND` | Entity missing or outside caller hospital scope |
| `409` | `DUPLICATE_TRANSFER_OPERATION` | Repeated dispatch/receipt, stale `version`, or reused `Idempotency-Key` |
| `409` | `QR_ALREADY_VERIFIED` | Transfer QR already redeemed (`qrVerifiedAt != null`) |
| `422` | `INSUFFICIENT_USABLE_STOCK` | Usable non-expired stock lower than requested quantity |
| `422` | `SAFETY_STOCK_VIOLATION` | Operation would breach donor hospital `safety_stock_qty` |
| `422` | `EXPIRED_BATCH_PROHIBITED` | Attempt to consume or transfer expired inventory batch |
| `422` | `QR_SIGNATURE_INVALID` | Tampered QR payload or mismatched `qrToken`/`signature` |
| `422` | `INVALID_STATE_TRANSITION` | Illegal transfer lifecycle transition |

---

## 2. Module 1 — Authentication & Role Management (`/api/v1/auth`)

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `POST /api/v1/auth/login` | Public | Authenticate email + password, return JWT + user profile |
| `GET /api/v1/auth/me` | Authenticated | Return current user (`id`, `email`, `fullName`, `role`, `hospitalId`, `hospitalName`) |
| `GET /api/v1/users` | `NETWORK_ADMIN`, `HOSPITAL_ADMIN` | List users (scoped to own hospital for `HOSPITAL_ADMIN`) |
| `POST /api/v1/users` | `NETWORK_ADMIN`, `HOSPITAL_ADMIN` | Create user (`HOSPITAL_ADMIN` restricted to own hospital & non-network roles) |
| `PATCH /api/v1/users/{id}/status` | `NETWORK_ADMIN`, `HOSPITAL_ADMIN` | Activate/deactivate user |

**`POST /api/v1/auth/login` Response (`200`)**:
```json
{
  "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresInSeconds": 3600,
    "user": {
      "id": 2,
      "email": "admin@citygeneral.med",
      "fullName": "Dr. Meera Nair",
      "role": "HOSPITAL_ADMIN",
      "hospitalId": 1,
      "hospitalCode": "HOSP-DEL-01",
      "hospitalName": "City General Hospital"
    }
  }
}
```

---

## 3. Module 2 — Hospital Management (`/api/v1/hospitals`)

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `GET /api/v1/hospitals` | Authenticated | `NETWORK_ADMIN`: all hospitals; hospital users: own hospital + directory summary for transfers |
| `GET /api/v1/hospitals/overview` | Authenticated | Live hospital operational overview (`usableStockUnits`, `criticalCount`, `expiringSoonCount`, `expiredCount`, `activeBatchesCount`, `healthScore`), strictly isolated to caller's hospital unless `NETWORK_ADMIN` |
| `GET /api/v1/hospitals/{id}` | `NETWORK_ADMIN`, own hospital users | Get hospital details |
| `POST /api/v1/hospitals` | `NETWORK_ADMIN` | Register a new hospital (`hospitalCode`, `name`, `city`, `state`, `latitude`, `longitude`) |
| `PATCH /api/v1/hospitals/{id}` | `NETWORK_ADMIN`, own `HOSPITAL_ADMIN` | Update contact details or active state |
| `GET /api/v1/hospitals/me/policies` | Own hospital staff | List `hospital_medicine_policies` |
| `PUT /api/v1/hospitals/me/policies/{medicineId}` | `HOSPITAL_ADMIN` | Set hospital-specific `safetyStockQty` & `reorderPointQty` |

---

## 4. Module 3 — Medicine Catalog (`/api/v1/medicines`)

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `GET /api/v1/medicines` | Authenticated | Search master medicines by `q` (generic name, brand, code, category), `category`, `storageType`, `activeOnly` |
| `GET /api/v1/medicines/{id}` | Authenticated | Get canonical medicine identity & defaults |
| `POST /api/v1/medicines` | `NETWORK_ADMIN` | Add canonical medicine (`medicineCode`, `genericName`, `brandName`, `dosageForm`, `strength`, `unitOfMeasure`, `category`, `storageType`, `defaultSafetyStockQty`, `minShelfLifeDays`) |
| `PUT` / `PATCH /api/v1/medicines/{id}` | `NETWORK_ADMIN` | Update metadata or default thresholds (`409` on duplicate canonical identity) |
| `DELETE /api/v1/medicines/{id}` | `NETWORK_ADMIN` | Soft-deactivate medicine (`active = false`) |

---

## 5. Module 4 — Batch-Wise Inventory (`/api/v1/inventory`)

> **No Direct Balance Overrides**: No `PUT`/`PATCH` endpoint accepts `quantityOnHand` directly; all quantity changes occur through the ledger-backed operations below.

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `GET /api/v1/inventory/batches` | Authenticated | List hospital-scoped batches (filter `hospitalId` for `NETWORK_ADMIN`, `medicineId`, `status`, `expiringWithinDays`, `q`) ordered FEFO |
| `GET /api/v1/inventory/summary` | Authenticated | Aggregated usable non-expired stock, expired stock, safety stock, and health per medicine |
| `POST /api/v1/inventory/opening-stock` | `PHARMACIST`, `HOSPITAL_ADMIN` | Register batch metadata (`supplierName`, `manufacturerName`, `manufactureDate`, `expiryDate`, `unitCost`) & opening quantity + `OPENING_STOCK` ledger |
| `POST /api/v1/inventory/purchase-receipts` | `PHARMACIST`, `HOSPITAL_ADMIN` | Record purchase receipt (creates or increments matching non-expired batch) + `PURCHASE_RECEIPT` ledger |
| `POST /api/v1/inventory/consumption` | `PHARMACIST`, `HOSPITAL_ADMIN` | Deduct non-expired stock (automatic FEFO or targeted `batchId`) + `CONSUMPTION` ledger |
| `POST /api/v1/inventory/adjustments` | `PHARMACIST`, `HOSPITAL_ADMIN` | Apply signed non-zero adjustment (`quantityDelta`, mandatory `reason`) with negative-stock guard + `ADJUSTMENT` ledger |
| `POST /api/v1/inventory/batches/{id}/write-off-expired` | `PHARMACIST`, `HOSPITAL_ADMIN` | Mark expired batch `EXPIRED` and record `EXPIRED_WRITE_OFF` ledger movement |

---

## 6. Module 5 — Inventory Movement Ledger (`/api/v1/ledger`)

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `GET /api/v1/ledger/movements` | Authenticated | Paginated immutable ledger scoped to caller hospital (filter `medicineId`, `batchId`, `movementType`, `from`, `to`) |

---

## 7. Module 6 — Daily Consumption Tracking (`/api/v1/consumption`)

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `GET /api/v1/consumption` | Authenticated | List daily consumption logs scoped to caller hospital (or `hospitalId` for `NETWORK_ADMIN`), filtered by `medicineId`, `fromDate`, `toDate` |
| `POST /api/v1/consumption` | `PHARMACIST`, `HOSPITAL_ADMIN` | Record consumption (`medicineId`, optional `batchId`, `consumptionDate`, `quantityConsumed`, `wardOrDepartment`, `notes`); atomically deducts FEFO non-expired batches & logs `CONSUMPTION` ledger entries + returns `{ consumption, fefoBatchDeductions }` |

**`POST /api/v1/consumption` Request**:
```json
{
  "medicineId": 10,
  "consumptionDate": "2026-12-04",
  "quantityConsumed": 35,
  "wardOrDepartment": "Emergency Ward",
  "notes": "Daily shift dispensing"
}
```

---

## 8. Modules 7 & 8 — Demand Forecasting & Held-Out Validation

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `GET /api/v1/forecasts` | Authenticated | List persisted `demand_forecasts` rows (`hospitalId`, `medicineId`, `confidence`, `shortageOnly`) including `avgLast7d`, `avgLast28d`, `avgDailyDemand`, `predicted7dDemand`, `predicted14dDemand`, `reorderPointQty`, `predictedShortageQty`, `daysOfCover`, `confidenceLevel`, and `modelVersion` (`WMA_7_28_V1`) |
| `GET /api/v1/forecasts/medicine/{medicineId}/trend` | Authenticated | Returns persisted forecast item, 28d historical + projected consumption/stock/reorder series (`horizonDays`), and leak-free walk-forward `evaluation` (`MAE`, `MAPE`) |
| `GET /api/v1/forecasts/evaluation` | Authenticated | Run walk-forward held-out backtest (`medicineId`, optional `hospitalId`, `holdoutDays`) returning `MAE`, `MAPE`, and per-day `points` (or `INSUFFICIENT_HISTORY` when history is too short) |
| `POST /api/v1/forecasts/recalculate` | `HOSPITAL_ADMIN`, `PHARMACIST`, `NETWORK_ADMIN` | Recompute & idempotently upsert `demand_forecasts` rows for today across hospital scope |

---

## 9. Module 9 — Smart Redistribution Recommendations (`/api/v1/redistribution`)

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `POST /api/v1/redistribution/generate` | `NETWORK_ADMIN`, `HOSPITAL_ADMIN`, `PHARMACIST` | Compute non-mutating recommendations matching shortages to donor surpluses by exact `medicineId` |
| `GET /api/v1/redistribution/recommendations` | Authenticated | List ranked `SUGGESTED` recommendations involving caller hospital (or all for `NETWORK_ADMIN`) |
| `POST /api/v1/redistribution/recommendations/{id}/dismiss` | `HOSPITAL_ADMIN`, `NETWORK_ADMIN` | Dismiss a recommendation without touching inventory |

**Recommendation Item Payload**:
```json
{
  "id": 41,
  "donorHospitalId": 2,
  "donorHospitalName": "Metro Care Hub",
  "receiverHospitalId": 1,
  "receiverHospitalName": "City General Hospital",
  "medicineId": 10,
  "medicineCode": "MED-AMOX-500-CAP",
  "medicineName": "Amoxicillin 500mg Capsule",
  "recommendedQty": 180,
  "donorUsableStock": 450,
  "donorSafetyStock": 100,
  "receiverUsableStock": 18,
  "receiverDaysOfCover": 1.20,
  "distanceKm": 14.60,
  "priorityScore": 92.50,
  "reasonSummary": "Critical shortage at City General (1.2 days cover). Metro Care Hub holds 350 surplus units above safety stock (14.6 km away).",
  "status": "SUGGESTED"
}
```

---

## 10. Modules 10 & 11 — Transfer Approval, Tracking & QR Verification (`/api/v1/transfers`)

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `GET /api/v1/transfers` | Authenticated | List transfers where caller hospital is donor or receiver (or all for `NETWORK_ADMIN`), filter by `status`, `direction=INCOMING|OUTGOING` |
| `GET /api/v1/transfers/{id}` | Participating hospital or `NETWORK_ADMIN` | Full transfer details, allocated batches, and `qrPayload` (populated from `APPROVED` onward with opaque `trackingCode` & `trackingPath`) |
| `GET /api/v1/transfers/track/{code}` | Participating hospital or `NETWORK_ADMIN` | Resolve an opaque tracking code (`MFT-...`) or transfer number to full transfer status & history timeline (`403` for unrelated hospitals) |
| `POST /api/v1/transfers` | `PHARMACIST`, `HOSPITAL_ADMIN` | Create transfer request (`REQUESTED`) manually or from `recommendationId` (requires `Idempotency-Key` optional/recommended) |
| `POST /api/v1/transfers/{id}/approve` | Donor `HOSPITAL_ADMIN` | Authorize transfer (`REQUESTED → APPROVED`); verifies donor non-expired surplus preserves safety stock and generates opaque tracking code (`MFT-XXXX-XXXX-XXXX`) |
| `POST /api/v1/transfers/{id}/reject` | Donor `HOSPITAL_ADMIN` | Reject transfer (`REQUESTED → REJECTED`) with `rejectionReason` |
| `POST /api/v1/transfers/{id}/cancel` | Participating `HOSPITAL_ADMIN` / requester | Cancel `REQUESTED` or `APPROVED` transfer before dispatch |
| `POST /api/v1/transfers/{id}/dispatch` | Donor `PHARMACIST`, `HOSPITAL_ADMIN` | Atomically lock & deduct donor FEFO batches, preserve protected reserve, write `TRANSFER_DISPATCH_OUT`, compute HMAC dispatch signature (`APPROVED → DISPATCHED`, optional `{ trackingCode }`, supports `Idempotency-Key`) |
| `POST /api/v1/transfers/track/{code}/dispatch` | Donor `PHARMACIST`, `HOSPITAL_ADMIN` | Verify opaque code matches transfer and execute atomic FEFO dispatch (`APPROVED → DISPATCHED`, supports `Idempotency-Key`) |
| `POST /api/v1/transfers/{id}/receive` | Receiver `PHARMACIST`, `HOSPITAL_ADMIN` | Record full or partial receipt (`quantityReceived`), credit receiver `inventory_batches` + `TRANSFER_RECEIPT_IN` ledger (`DISPATCHED → PARTIALLY_RECEIVED / RECEIVED`, supports `Idempotency-Key`) |
| `POST /api/v1/transfers/track/{code}/receive` | Receiver `PHARMACIST`, `HOSPITAL_ADMIN` | Verify opaque code and record full or partial receipt (`quantityReceived`, `notes`), crediting receiver stock atomically (`Idempotency-Key`) |
| `POST /api/v1/transfers/verify-qr` | Receiver `PHARMACIST`, `HOSPITAL_ADMIN` | Verify opaque `trackingCode` (or legacy signed `transferNumber`/`qrToken`/`signature`); atomically credit receiver batches (full or partial), write `TRANSFER_RECEIPT_IN`, mark `PARTIALLY_RECEIVED` or `RECEIVED` |

**`POST /api/v1/transfers` Request** *(supports `Idempotency-Key` header)*:
```json
{
  "recommendationId": 41,
  "donorHospitalId": 2,
  "receiverHospitalId": 1,
  "medicineId": 10,
  "requestedQty": 180,
  "priority": "HIGH",
  "reason": "Critical stockout coverage for Emergency Ward"
}
```

**`POST /api/v1/transfers/{id}/dispatch` Response (`200`)**:
```json
{
  "data": {
    "id": 12,
    "transferNumber": "TRF-2026-00012",
    "status": "DISPATCHED",
    "dispatchedQty": 180,
    "dispatchedAt": "2026-12-04T16:10:00.000Z",
    "allocatedBatches": [
      { "donorBatchId": 5, "batchNumber": "BATCH-AMX-2026-03", "expiryDate": "2027-01-15", "quantityAllocated": 180 }
    ],
    "qrPayload": {
      "trackingCode": "MFT-7X9K-2P4Q-8M3R",
      "trackingPath": "/transfers/track/MFT-7X9K-2P4Q-8M3R",
      "transferNumber": "TRF-2026-00012",
      "qrToken": "MFT-7X9K-2P4Q-8M3R",
      "signature": "9d8a22f3c1e8b4..."
    }
  }
}
```

**`POST /api/v1/transfers/verify-qr` Request** *(opaque code mode OR legacy signed payload)*:
```json
{
  "trackingCode": "MFT-7X9K-2P4Q-8M3R",
  "quantityReceived": 180,
  "notes": "Verified at cold-chain dock"
}
```

**`POST /api/v1/transfers/verify-qr` Response (`200`)**:
```json
{
  "data": {
    "id": 12,
    "transferNumber": "TRF-2026-00012",
    "status": "RECEIVED",
    "receivedAt": "2026-12-04T18:05:00.000Z",
    "qrVerifiedAt": "2026-12-04T18:05:00.000Z",
    "creditedBatches": [
      { "receiverBatchId": 88, "batchNumber": "BATCH-AMX-2026-03", "expiryDate": "2027-01-15", "quantityAllocated": 180 }
    ]
  }
}
```

---

## 11. Module 12 — Alerts & Analytics (`/api/v1/alerts`, `/api/v1/analytics`)

| Method & Path | Access | Description |
| :--- | :--- | :--- |
| `GET /api/v1/alerts` | Authenticated | List hospital alerts (or network alerts for `NETWORK_ADMIN`, optionally scoped by `hospitalId`) filtered by `status`, `severity`, `alertType` |
| `POST /api/v1/alerts/evaluate` | `NETWORK_ADMIN`, `HOSPITAL_ADMIN`, `PHARMACIST` | Trigger immediate evaluation of all 5 alert rules (`LOW_STOCK`, `STOCKOUT_RISK`, `EXPIRING_SOON`, `EXPIRED_BATCH`, `CRITICAL_INVENTORY`) with `dedup_key` idempotency and auto-resolution; returns `AlertEvaluationSummary` |
| `POST /api/v1/alerts/{id}/acknowledge` | `PHARMACIST`, `HOSPITAL_ADMIN`, `NETWORK_ADMIN` | Transition `OPEN → ACKNOWLEDGED` |
| `GET /api/v1/analytics/dashboard` | Authenticated | Dashboard overview separating `actualMetrics` (DB inventory, expiry, open alerts, pending transfers with `transfersModuleActive`) from `calculatedEstimates` (burn rate, days of cover, stockout risk), plus Recharts series (`consumptionTrend`, `stockHealthBreakdown`, `hospitalStockSeries`, `availableCategories`). Supports `hospitalId`, `days`, `category` query params |
| `GET /api/v1/analytics/reports` | Authenticated | Live transfer fulfillment & ledger breakdown analytics (`totalTransfersCount`, `completedTransfersCount`, `inTransitTransfersCount`, `totalUnitsDispatched`, `totalUnitsReceived`, `nearExpiryUnitsRescued`, `totalStockMovements`, `movementBreakdown`, `hospitalTransferSummary`), isolated to caller hospital unless `NETWORK_ADMIN` (supports `?hospitalId=`) |

**`POST /api/v1/alerts/evaluate` Response (`200`)**:
```json
{
  "data": {
    "createdCount": 2,
    "updatedCount": 3,
    "resolvedCount": 1,
    "activeOpenCount": 5
  }
}
```

**`GET /api/v1/analytics/dashboard` Response (`200`)**:
```json
{
  "data": {
    "actualMetrics": {
      "totalHospitals": 4,
      "totalMedicines": 10,
      "totalAvailableStock": 14820,
      "lowStockMedicines": 3,
      "expiringBatches": 4,
      "expiredBatches": 1,
      "openAlerts": 6,
      "pendingTransferRequests": 0,
      "transfersModuleActive": false,
      "expiringThresholdDays": 45
    },
    "calculatedEstimates": {
      "estimationWindowDays": 14,
      "stockoutRiskThresholdDays": 5,
      "estimatedDailyBurnRate": 324.5,
      "estimatedDaysOfCover": 45.67,
      "stockoutRiskMedicinesCount": 2,
      "methodologyNote": "Estimated from actual daily_consumptions over trailing 14-day window; clearly separate from recorded inventory."
    },
    "consumptionTrend": [],
    "stockHealthBreakdown": [],
    "hospitalStockSeries": [],
    "availableCategories": ["Antibiotic", "Endocrine"]
  }
}
```
