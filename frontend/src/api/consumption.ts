import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type {
  DailyConsumptionItem,
  RecordConsumptionPayload,
  RecordConsumptionResult,
} from '../types/mediflow';

export interface ConsumptionFilterParams {
  hospitalId?: number;
  medicineId?: number;
  fromDate?: string;
  toDate?: string;
}

export function useDailyConsumptions(params: ConsumptionFilterParams) {
  return useQuery({
    queryKey: ['daily-consumptions', params],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<DailyConsumptionItem[]>>('/consumption', {
        params: {
          hospitalId: params.hospitalId || undefined,
          medicineId: params.medicineId || undefined,
          fromDate: params.fromDate || undefined,
          toDate: params.toDate || undefined,
        },
      });
      return res.data.data;
    },
  });
}

export function useRecordDailyConsumption() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: RecordConsumptionPayload) => {
      const res = await apiClient.post<ApiEnvelope<RecordConsumptionResult>>('/consumption', payload);
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['daily-consumptions'] });
      qc.invalidateQueries({ queryKey: ['inventory-batches'] });
      qc.invalidateQueries({ queryKey: ['inventory-summary'] });
      qc.invalidateQueries({ queryKey: ['stock-movements'] });
      qc.invalidateQueries({ queryKey: ['dashboard-analytics'] });
      qc.invalidateQueries({ queryKey: ['alerts'] });
      qc.invalidateQueries({ queryKey: ['forecasts'] });
      qc.invalidateQueries({ queryKey: ['forecast-trend'] });
    },
  });
}
