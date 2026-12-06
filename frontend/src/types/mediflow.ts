export type UserRole = 'NETWORK_ADMIN' | 'HOSPITAL_ADMIN' | 'PHARMACIST' | 'ANALYST';

export type StorageType = 'AMBIENT' | 'COLD_CHAIN' | 'CONTROLLED';
export type BatchStatus = 'ACTIVE' | 'DEPLETED' | 'EXPIRED' | 'QUARANTINED';
export type MovementType =
  | 'OPENING_STOCK'
  | 'PURCHASE_RECEIPT'
  | 'CONSUMPTION'
  | 'ADJUSTMENT'
  | 'EXPIRED_WRITE_OFF'
  | 'TRANSFER_DISPATCH_OUT'
  | 'TRANSFER_RECEIPT_IN';

export interface DemoUser {
  id: number;
  email: string;
  fullName: string;
  role: UserRole;
  hospitalId: number | null;
  hospitalName: string;
  hospitalCode: string;
}

export interface HospitalSummaryItem {
  id: number;
  hospitalCode: string;
  name: string;
  city: string;
  state: string;
  active: boolean;
}

export interface MedicineItem {
  id: number;
  medicineCode: string;
  genericName: string;
  brandName: string;
  dosageForm: string;
  strength: string;
  unitOfMeasure: string;
  category: string;
  storageType: StorageType;
  defaultSafetyStockQty: number;
  minShelfLifeDays: number;
  active: boolean;
  createdAt?: string;
  updatedAt?: string;
}

export interface CreateMedicinePayload {
  medicineCode: string;
  genericName: string;
  brandName: string;
  dosageForm: string;
  strength: string;
  unitOfMeasure: string;
  category: string;
  storageType: StorageType;
  defaultSafetyStockQty: number;
  minShelfLifeDays: number;
}

export interface UpdateMedicinePayload {
  genericName: string;
  brandName: string;
  dosageForm: string;
  strength: string;
  unitOfMeasure: string;
  category: string;
  storageType: StorageType;
  defaultSafetyStockQty: number;
  minShelfLifeDays: number;
  active?: boolean;
}

export interface InventoryBatchItem {
  id: number;
  hospitalId: number;
  hospitalName: string;
  medicineId: number;
  medicineCode: string;
  medicineName: string;
  brandName?: string;
  unitOfMeasure?: string;
  batchNumber: string;
  supplierName?: string;
  manufacturerName?: string;
  manufactureDate?: string;
  expiryDate: string;
  daysRemaining: number;
  expiringSoon?: boolean;
  initialQuantity?: number;
  quantityOnHand: number;
  safetyStockQty: number;
  unitCost: number;
  status: BatchStatus | 'EXPIRING_SOON';
  receivedAt?: string;
}

export interface InventorySummaryItem {
  hospitalId: number;
  hospitalName: string;
  medicineId: number;
  medicineCode: string;
  medicineName: string;
  unitOfMeasure: string;
  usableStockQty: number;
  expiredStockQty: number;
  expiringWithin45dQty: number;
  activeBatchCount: number;
  safetyStockQty: number;
  stockHealth: 'CRITICAL' | 'LOW' | 'HEALTHY';
}

export interface OpeningStockPayload {
  medicineId: number;
  batchNumber: string;
  supplierName: string;
  manufacturerName: string;
  manufactureDate: string;
  expiryDate: string;
  quantity: number;
  unitCost: number;
  notes?: string;
}

export interface PurchaseReceiptPayload extends OpeningStockPayload {
  referenceCode?: string;
}

export interface ConsumptionPayload {
  medicineId: number;
  batchId?: number;
  quantity: number;
  wardOrDepartment?: string;
  notes?: string;
}

export interface StockAdjustmentPayload {
  batchId: number;
  quantityDelta: number;
  reason: string;
  referenceCode?: string;
}

export interface StockOperationResponse {
  movementType: string;
  totalQuantityChanged: number;
  affectedBatches: Array<{
    movementId: number;
    batchId: number;
    batchNumber: string;
    quantityDelta: number;
    balanceAfter: number;
  }>;
}

export interface StockMovementItem {
  id: number;
  hospitalId: number;
  hospitalName: string;
  medicineId: number;
  medicineCode: string;
  medicineName: string;
  batchId: number;
  batchNumber: string;
  movementType: MovementType;
  quantityDelta: number;
  balanceAfter: number;
  referenceType: string;
  referenceId: number | null;
  referenceCode: string | null;
  performedBy: number;
  performedByName: string;
  notes: string | null;
  createdAt: string;
}

export type AlertType =
  | 'LOW_STOCK'
  | 'STOCKOUT_RISK'
  | 'EXPIRING_SOON'
  | 'EXPIRED_BATCH'
  | 'CRITICAL_INVENTORY';
export type AlertSeverity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
export type AlertStatus = 'OPEN' | 'ACKNOWLEDGED' | 'RESOLVED';

export interface DailyConsumptionItem {
  id: number;
  hospitalId: number;
  hospitalName: string;
  medicineId: number;
  medicineCode: string;
  medicineName: string;
  unitOfMeasure: string;
  consumptionDate: string;
  quantityConsumed: number;
  wardOrDepartment: string | null;
  notes: string | null;
  recordedBy: number;
  recordedByName: string;
  createdAt: string;
}

export interface RecordConsumptionPayload {
  medicineId: number;
  batchId?: number;
  consumptionDate?: string;
  quantityConsumed: number;
  wardOrDepartment?: string;
  notes?: string;
}

export interface RecordConsumptionResult {
  consumption: DailyConsumptionItem;
  fefoBatchDeductions: Array<{
    movementId: number;
    batchId: number;
    batchNumber: string;
    quantityDelta: number;
    balanceAfter: number;
  }>;
}

export interface AlertItem {
  id: number;
  hospitalId?: number;
  hospitalName: string;
  medicineId?: number | null;
  medicineCode?: string | null;
  medicineName: string | null;
  batchId?: number | null;
  batchNumber?: string | null;
  alertType:
    | AlertType
    | 'SHORTAGE_CRITICAL'
    | 'EXPIRY_RISK'
    | 'TRANSFER_APPROVAL_NEEDED';
  severity: AlertSeverity;
  status: AlertStatus;
  title: string;
  message: string;
  calculatedEstimate?: boolean;
  createdAt: string;
  updatedAt?: string;
  acknowledgedAt?: string | null;
  resolvedAt?: string | null;
}

export interface AlertEvaluationSummary {
  createdCount: number;
  updatedCount: number;
  resolvedCount: number;
  activeOpenCount: number;
}

export interface DashboardAnalyticsResponse {
  actualMetrics: {
    totalHospitals: number;
    totalMedicines: number;
    totalAvailableStock: number;
    lowStockMedicines: number;
    expiringBatches: number;
    expiredBatches: number;
    openAlerts: number;
    pendingTransferRequests: number;
    transfersModuleActive: boolean;
    expiringThresholdDays: number;
  };
  calculatedEstimates: {
    estimationWindowDays: number;
    stockoutRiskThresholdDays: number;
    estimatedDailyBurnRate: number;
    estimatedDaysOfCover: number | null;
    stockoutRiskMedicinesCount: number;
    methodologyNote: string;
  };
  consumptionTrend: Array<{
    date: string;
    label: string;
    actualConsumedQty: number;
    estimatedDailyAverage: number;
  }>;
  stockHealthBreakdown: Array<{
    bucket: string;
    count: number;
    kind: string;
  }>;
  hospitalStockSeries: Array<{
    hospitalId: number;
    hospitalName: string;
    usableStock: number;
    expiringSoonStock: number;
    expiredStock: number;
    openAlerts: number;
  }>;
  availableCategories: string[];
}

export type ForecastConfidence = 'HIGH' | 'MEDIUM' | 'LOW' | 'UNAVAILABLE';

export interface LiveForecastItem {
  id: number;
  hospitalId: number;
  hospitalName: string;
  medicineId: number;
  medicineCode: string;
  medicineName: string;
  unitOfMeasure: string;
  category: string;
  forecastDate: string;
  avgLast7d: number;
  avgLast28d: number;
  avgDailyDemand: number;
  predicted7dDemand: number;
  predicted14dDemand: number;
  currentUsableStock: number;
  safetyStockQty: number;
  reorderPointQty: number;
  predictedShortageQty: number;
  daysOfCover: number | null;
  confidenceLevel: ForecastConfidence;
  historyDaysCount: number;
  confidenceReason: string | null;
  riskLevel: 'HEALTHY' | 'MEDIUM' | 'HIGH' | 'CRITICAL' | 'NO_DEMAND';
  modelVersion: string;
  calculatedAt: string;
}

export interface ForecastRecalculateSummary {
  forecastDate: string;
  modelVersion: string;
  pairsEvaluated: number;
  unavailableCount: number;
  lowConfidenceCount: number;
  shortageCount: number;
}

export interface ForecastTrendPoint {
  date: string;
  label: string;
  kind: 'HISTORICAL' | 'FORECAST';
  historicalConsumption: number | null;
  predictedConsumption: number | null;
  availableStock: number | null;
  reorderThreshold: number;
}

export interface EvaluationPoint {
  date: string;
  actualConsumption: number;
  predictedConsumption: number;
  absoluteError: number;
  percentageError: number | null;
}

export interface HeldOutEvaluation {
  hospitalId: number;
  hospitalName: string;
  medicineId: number;
  medicineCode: string;
  medicineName: string;
  modelVersion: string;
  status: 'EVALUATED' | 'INSUFFICIENT_HISTORY';
  holdoutDaysRequested: number;
  evaluatedPointsCount: number;
  mapeEvaluatedPointsCount: number;
  mae: number | null;
  mape: number | null;
  note: string;
  points: EvaluationPoint[];
}

export interface ForecastTrendAndEvaluation {
  forecast: LiveForecastItem;
  series: ForecastTrendPoint[];
  evaluation: HeldOutEvaluation;
}

export type RecommendationStatus = 'SUGGESTED' | 'CONVERTED' | 'DISMISSED' | 'EXPIRED';

export interface LiveRecommendationItem {
  id: number;
  donorHospitalId: number;
  donorHospitalName: string;
  receiverHospitalId: number;
  receiverHospitalName: string;
  medicineId: number;
  medicineCode: string;
  medicineName: string;
  dosageForm: string;
  strength: string;
  unitOfMeasure: string;
  recommendedQty: number;
  donorUsableStock: number;
  donorSafetyStock: number;
  donorProtectedStock: number;
  donorSurplus: number;
  eligibleBatchQty: number;
  receiverUsableStock: number;
  destinationTargetStock: number;
  destinationDeficit: number;
  receiverDaysOfCover: number | null;
  distanceKm: number;
  priorityScore: number;
  nearExpiryRescue: boolean;
  fefoBatchSummary: string | null;
  reasonSummary: string;
  status: RecommendationStatus;
  generatedAt: string;
  expiresAt: string;
}

export interface GenerateRecommendationsResult {
  recommendationsGenerated: number;
  expiredPreviousCount: number;
  generatedAt: string;
}

export type LiveTransferStatus =
  | 'REQUESTED'
  | 'APPROVED'
  | 'REJECTED'
  | 'DISPATCHED'
  | 'PARTIALLY_RECEIVED'
  | 'RECEIVED'
  | 'CANCELLED';

export type TransferPriority = 'EMERGENCY' | 'HIGH' | 'NORMAL';

export interface TransferBatchAllocationItem {
  id: number;
  donorBatchId: number;
  receiverBatchId: number | null;
  batchNumber: string;
  expiryDate: string;
  quantityAllocated: number;
  quantityReceived: number;
  remainingToReceive: number;
}

export interface TransferReceiptRecordItem {
  id: number;
  quantityReceived: number;
  verifiedByQr: boolean;
  receivedBy: number;
  receivedByName: string;
  notes: string | null;
  receivedAt: string;
}

export interface LiveTransferItem {
  id: number;
  transferNumber: string;
  recommendationId: number | null;
  donorHospitalId: number;
  donorHospitalName: string;
  receiverHospitalId: number;
  receiverHospitalName: string;
  medicineId: number;
  medicineCode: string;
  medicineName: string;
  dosageForm: string;
  strength: string;
  unitOfMeasure: string;
  requestedQty: number;
  dispatchedQty: number | null;
  receivedQty: number;
  remainingQty: number;
  status: LiveTransferStatus;
  priority: TransferPriority;
  reason: string | null;
  rejectionReason: string | null;
  cancellationReason: string | null;
  receiptNotes: string | null;
  requestedByName: string;
  approvedByName: string | null;
  dispatchedByName: string | null;
  receivedByName: string | null;
  cancelledByName: string | null;
  approvedAt: string | null;
  dispatchedAt: string | null;
  receivedAt: string | null;
  cancelledAt: string | null;
  qrVerifiedAt: string | null;
  qrPayload: {
    trackingCode: string;
    trackingPath: string;
    transferNumber: string;
    qrToken: string;
    signature: string | null;
  } | null;
  allocatedBatches: TransferBatchAllocationItem[];
  receipts: TransferReceiptRecordItem[];
  createdAt: string;
}

export interface CreateTransferPayload {
  recommendationId?: number;
  donorHospitalId: number;
  receiverHospitalId: number;
  medicineId: number;
  requestedQty: number;
  priority?: TransferPriority;
  reason?: string;
}

export interface ReceiveTransferPayload {
  quantityReceived?: number;
  notes?: string;
}

export interface VerifyQrPayload {
  trackingCode?: string;
  transferNumber?: string;
  qrToken?: string;
  signature?: string;
  quantityReceived?: number;
  notes?: string;
}

export interface HospitalOverviewItem {
  id: number;
  hospitalCode: string;
  name: string;
  city: string;
  state: string;
  latitude: number;
  longitude: number;
  contactPhone: string | null;
  contactEmail: string | null;
  active: boolean;
  usableStockUnits: number;
  criticalCount: number;
  expiringSoonCount: number;
  expiredCount: number;
  activeBatchesCount: number;
  healthScore: number;
}

export interface ReportsAnalyticsResponse {
  totalTransfersCount: number;
  completedTransfersCount: number;
  inTransitTransfersCount: number;
  totalUnitsDispatched: number;
  totalUnitsReceived: number;
  nearExpiryUnitsRescued: number;
  totalStockMovements: number;
  movementBreakdown: Array<{
    movementType: string;
    entryCount: number;
    netUnits: number;
  }>;
  hospitalTransferSummary: Array<{
    hospitalId: number;
    hospitalName: string;
    sentUnits: number;
    receivedUnits: number;
    nearExpiryRescued: number;
  }>;
}
