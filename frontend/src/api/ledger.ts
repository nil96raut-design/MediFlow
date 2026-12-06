import { useQuery } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type { MovementType, StockMovementItem } from '../types/mediflow';

export interface LedgerFilterParams {
  hospitalId?: number;
  medicineId?: number;
  batchId?: number;
  movementType?: MovementType | 'ALL';
}

export function useStockMovements(params: LedgerFilterParams) {
  return useQuery({
    queryKey: ['stock-movements', params],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<StockMovementItem[]>>('/ledger/movements', {
        params: {
          hospitalId: params.hospitalId || undefined,
          medicineId: params.medicineId || undefined,
          batchId: params.batchId || undefined,
          movementType: params.movementType && params.movementType !== 'ALL' ? params.movementType : undefined,
        },
      });
      return res.data.data;
    },
  });
}
