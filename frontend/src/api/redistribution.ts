import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type {
  GenerateRecommendationsResult,
  LiveRecommendationItem,
  RecommendationStatus,
} from '../types/mediflow';

export function useRecommendations(status?: RecommendationStatus | 'ALL') {
  return useQuery({
    queryKey: ['recommendations', status],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<LiveRecommendationItem[]>>(
        '/redistribution/recommendations',
        {
          params: {
            status: status && status !== 'ALL' ? status : undefined,
          },
        }
      );
      return res.data.data;
    },
  });
}

export function useGenerateRecommendations() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async () => {
      const res = await apiClient.post<ApiEnvelope<GenerateRecommendationsResult>>(
        '/redistribution/generate'
      );
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['recommendations'] });
    },
  });
}

export function useDismissRecommendation() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (id: number) => {
      const res = await apiClient.post<ApiEnvelope<LiveRecommendationItem>>(
        `/redistribution/recommendations/${id}/dismiss`
      );
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['recommendations'] });
    },
  });
}
