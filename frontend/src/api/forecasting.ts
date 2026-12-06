import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type {
  ForecastConfidence,
  ForecastRecalculateSummary,
  ForecastTrendAndEvaluation,
  LiveForecastItem,
} from '../types/mediflow';

export interface ForecastFilterParams {
  hospitalId?: number;
  medicineId?: number;
  confidence?: ForecastConfidence | 'ALL';
  shortageOnly?: boolean;
}

export function useForecasts(params: ForecastFilterParams) {
  return useQuery({
    queryKey: ['forecasts', params],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<LiveForecastItem[]>>('/forecasts', {
        params: {
          hospitalId: params.hospitalId || undefined,
          medicineId: params.medicineId || undefined,
          confidence: params.confidence && params.confidence !== 'ALL' ? params.confidence : undefined,
          shortageOnly: params.shortageOnly ? true : undefined,
        },
      });
      return res.data.data;
    },
  });
}

export function useRecalculateForecasts() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (hospitalId?: number) => {
      const res = await apiClient.post<ApiEnvelope<ForecastRecalculateSummary>>(
        '/forecasts/recalculate',
        null,
        {
          params: {
            hospitalId: hospitalId || undefined,
          },
        }
      );
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['forecasts'] });
      qc.invalidateQueries({ queryKey: ['forecast-trend'] });
    },
  });
}

export function useForecastTrendAndEvaluation(params: {
  hospitalId?: number;
  medicineId?: number;
  horizonDays?: number;
  holdoutDays?: number;
}) {
  return useQuery({
    queryKey: ['forecast-trend', params],
    enabled: Boolean(params.medicineId),
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<ForecastTrendAndEvaluation>>(
        `/forecasts/medicine/${params.medicineId}/trend`,
        {
          params: {
            hospitalId: params.hospitalId || undefined,
            horizonDays: params.horizonDays ?? 14,
            holdoutDays: params.holdoutDays ?? 7,
          },
        }
      );
      return res.data.data;
    },
  });
}
