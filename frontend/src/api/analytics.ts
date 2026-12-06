import { useQuery } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type { DashboardAnalyticsResponse, ReportsAnalyticsResponse } from '../types/mediflow';

export interface DashboardFilterParams {
  hospitalId?: number;
  days?: number;
  category?: string;
}

export function useDashboardAnalytics(params: DashboardFilterParams) {
  return useQuery({
    queryKey: ['dashboard-analytics', params],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<DashboardAnalyticsResponse>>('/analytics/dashboard', {
        params: {
          hospitalId: params.hospitalId || undefined,
          days: params.days || 14,
          category: params.category && params.category !== 'ALL' ? params.category : undefined,
        },
      });
      return res.data.data;
    },
  });
}

export function useReportsAnalytics(hospitalId?: number) {
  return useQuery({
    queryKey: ['reports-analytics', hospitalId],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<ReportsAnalyticsResponse>>('/analytics/reports', {
        params: {
          hospitalId: hospitalId || undefined,
        },
      });
      return res.data.data;
    },
  });
}
