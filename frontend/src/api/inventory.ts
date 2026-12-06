import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type {
  BatchStatus,
  ConsumptionPayload,
  InventoryBatchItem,
  InventorySummaryItem,
  OpeningStockPayload,
  PurchaseReceiptPayload,
  StockAdjustmentPayload,
  StockOperationResponse,
} from '../types/mediflow';

export interface BatchFilterParams {
  hospitalId?: number;
  medicineId?: number;
  status?: BatchStatus | 'ALL';
  expiringWithinDays?: number;
  q?: string;
}

export function useInventoryBatches(params: BatchFilterParams) {
  return useQuery({
    queryKey: ['inventory-batches', params],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<InventoryBatchItem[]>>('/inventory/batches', {
        params: {
          hospitalId: params.hospitalId || undefined,
          medicineId: params.medicineId || undefined,
          status: params.status && params.status !== 'ALL' ? params.status : undefined,
          expiringWithinDays: params.expiringWithinDays || undefined,
          q: params.q || undefined,
        },
      });
      return res.data.data;
    },
  });
}

export function useInventorySummary(hospitalId?: number) {
  return useQuery({
    queryKey: ['inventory-summary', hospitalId],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<InventorySummaryItem[]>>('/inventory/summary', {
        params: { hospitalId: hospitalId || undefined },
      });
      return res.data.data;
    },
  });
}

function useInvalidateInventory() {
  const qc = useQueryClient();
  return () => {
    qc.invalidateQueries({ queryKey: ['inventory-batches'] });
    qc.invalidateQueries({ queryKey: ['inventory-summary'] });
    qc.invalidateQueries({ queryKey: ['stock-movements'] });
  };
}

export function useOpeningStock() {
  const invalidate = useInvalidateInventory();
  return useMutation({
    mutationFn: async (payload: OpeningStockPayload) => {
      const res = await apiClient.post<ApiEnvelope<StockOperationResponse>>(
        '/inventory/opening-stock',
        payload
      );
      return res.data.data;
    },
    onSuccess: invalidate,
  });
}

export function usePurchaseReceipt() {
  const invalidate = useInvalidateInventory();
  return useMutation({
    mutationFn: async (payload: PurchaseReceiptPayload) => {
      const res = await apiClient.post<ApiEnvelope<StockOperationResponse>>(
        '/inventory/purchase-receipts',
        payload
      );
      return res.data.data;
    },
    onSuccess: invalidate,
  });
}

export function useRecordConsumption() {
  const invalidate = useInvalidateInventory();
  return useMutation({
    mutationFn: async (payload: ConsumptionPayload) => {
      const res = await apiClient.post<ApiEnvelope<StockOperationResponse>>(
        '/inventory/consumption',
        payload
      );
      return res.data.data;
    },
    onSuccess: invalidate,
  });
}

export function useStockAdjustment() {
  const invalidate = useInvalidateInventory();
  return useMutation({
    mutationFn: async (payload: StockAdjustmentPayload) => {
      const res = await apiClient.post<ApiEnvelope<StockOperationResponse>>(
        '/inventory/adjustments',
        payload
      );
      return res.data.data;
    },
    onSuccess: invalidate,
  });
}

export function useWriteOffExpired() {
  const invalidate = useInvalidateInventory();
  return useMutation({
    mutationFn: async ({ batchId, reason }: { batchId: number; reason?: string }) => {
      const res = await apiClient.post<ApiEnvelope<StockOperationResponse>>(
        `/inventory/batches/${batchId}/write-off-expired`,
        null,
        { params: { reason: reason || undefined } }
      );
      return res.data.data;
    },
    onSuccess: invalidate,
  });
}
